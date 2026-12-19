package rvemu

class Cpu(val memory: Memory, var pc: Long, val ecall: (Cpu) -> Unit) {
    val registers = LongArray(32)
    private val csrs = LongArray(4096)

    fun step(disassemble: Boolean = false): String? {
        registers[0] = 0
        val address = pc
        if (address and 3L != 0L) throw EmulationException("misaligned instruction address: ${hex(address)}")
        val instruction = memory.fetch32(address)
        val opcode = instruction and 0x7f
        val rd = instruction ushr 7 and 31
        val funct3 = instruction ushr 12 and 7
        val rs1 = instruction ushr 15 and 31
        val rs2 = instruction ushr 20 and 31
        val funct7 = instruction ushr 25
        val a = registers[rs1]
        val b = registers[rs2]
        val immediate = (instruction shr 20).toLong()
        var next = address + 4
        var result: Long? = null
        var text: String? = null
        fun illegal(): Nothing = throw EmulationException("illegal instruction 0x${instruction.toUInt().toString(16)} at ${hex(address)}")
        fun target(value: Long): Long {
            if (value and 3L != 0L) throw EmulationException("misaligned branch target: ${hex(value)}")
            return value
        }
        fun alu(name: String) = "$name x$rd, x$rs1, x$rs2"
        fun imm(name: String, value: Long = immediate) = "$name x$rd, x$rs1, $value"
        when (opcode) {
            0x37 -> { result = (instruction and -4096).toLong(); if (disassemble) text = "lui x$rd, 0x${(instruction ushr 12).toString(16)}" }
            0x17 -> { result = address + (instruction and -4096).toLong(); if (disassemble) text = "auipc x$rd, 0x${(instruction ushr 12).toString(16)}" }
            0x6f -> {
                val offset = signExtend(((instruction ushr 31) shl 20) or ((instruction ushr 12 and 255) shl 12) or
                    ((instruction ushr 20 and 1) shl 11) or ((instruction ushr 21 and 1023) shl 1), 21)
                next = target(address + offset); result = address + 4
                if (disassemble) text = "jal x$rd, ${hex(next)}"
            }
            0x67 -> {
                if (funct3 != 0) illegal()
                next = target((a + immediate) and -2L); result = address + 4
                if (disassemble) text = "jalr x$rd, $immediate(x$rs1)"
            }
            0x63 -> {
                val offset = signExtend(((instruction ushr 31) shl 12) or ((instruction ushr 7 and 1) shl 11) or
                    ((instruction ushr 25 and 63) shl 5) or ((instruction ushr 8 and 15) shl 1), 13)
                val (name, taken) = when (funct3) {
                    0 -> "beq" to (a == b)
                    1 -> "bne" to (a != b)
                    4 -> "blt" to (a < b)
                    5 -> "bge" to (a >= b)
                    6 -> "bltu" to (java.lang.Long.compareUnsigned(a, b) < 0)
                    7 -> "bgeu" to (java.lang.Long.compareUnsigned(a, b) >= 0)
                    else -> illegal()
                }
                if (taken) next = target(address + offset)
                if (disassemble) text = "$name x$rs1, x$rs2, ${hex(address + offset)}"
            }
            0x03 -> {
                val location = a + immediate
                val name: String
                when (funct3) {
                    0 -> { name = "lb"; result = memory.read8(location).toByte().toLong() }
                    1 -> { name = "lh"; result = memory.read16(location).toShort().toLong() }
                    2 -> { name = "lw"; result = memory.read32(location).toLong() }
                    3 -> { name = "ld"; result = memory.read64(location) }
                    4 -> { name = "lbu"; result = memory.read8(location).toLong() }
                    5 -> { name = "lhu"; result = memory.read16(location).toLong() }
                    6 -> { name = "lwu"; result = memory.read32(location).toLong() and 0xffffffffL }
                    else -> illegal()
                }
                if (disassemble) text = "$name x$rd, $immediate(x$rs1)"
            }
            0x23 -> {
                val offset = signExtend((instruction ushr 25 shl 5) or (instruction ushr 7 and 31), 12)
                val location = a + offset
                val name = when (funct3) {
                    0 -> { memory.write8(location, b.toInt()); "sb" }
                    1 -> { memory.write16(location, b.toInt()); "sh" }
                    2 -> { memory.write32(location, b.toInt()); "sw" }
                    3 -> { memory.write64(location, b); "sd" }
                    else -> illegal()
                }
                if (disassemble) text = "$name x$rs2, $offset(x$rs1)"
            }
            0x13 -> {
                val shift = rs2 or ((funct7 and 1) shl 5)
                val name = when (funct3) {
                    0 -> { result = a + immediate; "addi" }
                    2 -> { result = bit(a < immediate); "slti" }
                    3 -> { result = bit(java.lang.Long.compareUnsigned(a, immediate) < 0); "sltiu" }
                    4 -> { result = a xor immediate; "xori" }
                    6 -> { result = a or immediate; "ori" }
                    7 -> { result = a and immediate; "andi" }
                    1 -> { if (funct7 ushr 1 != 0) illegal(); result = a shl shift; "slli" }
                    5 -> when (funct7 ushr 1) {
                        0 -> { result = a ushr shift; "srli" }
                        16 -> { result = a shr shift; "srai" }
                        else -> illegal()
                    }
                    else -> illegal()
                }
                if (disassemble) text = imm(name, if (funct3 == 1 || funct3 == 5) shift.toLong() else immediate)
            }
            0x1b -> {
                val name = when (funct3) {
                    0 -> { result = (a + immediate).toInt().toLong(); "addiw" }
                    1 -> { if (funct7 != 0) illegal(); result = (a.toInt() shl rs2).toLong(); "slliw" }
                    5 -> when (funct7) {
                        0 -> { result = (a.toInt() ushr rs2).toLong(); "srliw" }
                        32 -> { result = (a.toInt() shr rs2).toLong(); "sraiw" }
                        else -> illegal()
                    }
                    else -> illegal()
                }
                if (disassemble) text = imm(name, if (funct3 == 0) immediate else rs2.toLong())
            }
            0x33 -> {
                val name = if (funct7 == 1) {
                    when (funct3) {
                        0 -> { result = a * b; "mul" }
                        1 -> { result = Math.multiplyHigh(a, b); "mulh" }
                        2 -> { result = Math.multiplyHigh(a, b) + if (b < 0) a else 0; "mulhsu" }
                        3 -> { result = Math.multiplyHigh(a, b) + (if (a < 0) b else 0) + (if (b < 0) a else 0); "mulhu" }
                        4 -> { result = if (b == 0L) -1 else if (a == Long.MIN_VALUE && b == -1L) a else a / b; "div" }
                        5 -> { result = if (b == 0L) -1 else java.lang.Long.divideUnsigned(a, b); "divu" }
                        6 -> { result = if (b == 0L) a else if (a == Long.MIN_VALUE && b == -1L) 0 else a % b; "rem" }
                        7 -> { result = if (b == 0L) a else java.lang.Long.remainderUnsigned(a, b); "remu" }
                        else -> illegal()
                    }
                } else {
                    when (funct3) {
                        0 -> when (funct7) { 0 -> { result = a + b; "add" }; 32 -> { result = a - b; "sub" }; else -> illegal() }
                        1 -> { if (funct7 != 0) illegal(); result = a shl (b.toInt() and 63); "sll" }
                        2 -> { if (funct7 != 0) illegal(); result = bit(a < b); "slt" }
                        3 -> { if (funct7 != 0) illegal(); result = bit(java.lang.Long.compareUnsigned(a, b) < 0); "sltu" }
                        4 -> { if (funct7 != 0) illegal(); result = a xor b; "xor" }
                        5 -> when (funct7) { 0 -> { result = a ushr (b.toInt() and 63); "srl" }; 32 -> { result = a shr (b.toInt() and 63); "sra" }; else -> illegal() }
                        6 -> { if (funct7 != 0) illegal(); result = a or b; "or" }
                        7 -> { if (funct7 != 0) illegal(); result = a and b; "and" }
                        else -> illegal()
                    }
                }
                if (disassemble) text = alu(name)
            }
            0x3b -> {
                val left = a.toInt()
                val right = b.toInt()
                val name = if (funct7 == 1) {
                    when (funct3) {
                        0 -> { result = (left * right).toLong(); "mulw" }
                        4 -> { result = (if (right == 0) -1 else if (left == Int.MIN_VALUE && right == -1) left else left / right).toLong(); "divw" }
                        5 -> { result = (if (right == 0) -1 else Integer.divideUnsigned(left, right)).toLong(); "divuw" }
                        6 -> { result = (if (right == 0) left else if (left == Int.MIN_VALUE && right == -1) 0 else left % right).toLong(); "remw" }
                        7 -> { result = (if (right == 0) left else Integer.remainderUnsigned(left, right)).toLong(); "remuw" }
                        else -> illegal()
                    }
                } else {
                    when (funct3) {
                        0 -> when (funct7) { 0 -> { result = (left + right).toLong(); "addw" }; 32 -> { result = (left - right).toLong(); "subw" }; else -> illegal() }
                        1 -> { if (funct7 != 0) illegal(); result = (left shl (right and 31)).toLong(); "sllw" }
                        5 -> when (funct7) { 0 -> { result = (left ushr (right and 31)).toLong(); "srlw" }; 32 -> { result = (left shr (right and 31)).toLong(); "sraw" }; else -> illegal() }
                        else -> illegal()
                    }
                }
                if (disassemble) text = alu(name)
            }
            0x0f -> {
                val name = when (funct3) { 0 -> "fence"; 1 -> "fence.i"; else -> illegal() }
                if (disassemble) text = name
            }
            0x73 -> {
                if (funct3 == 0) {
                    val name = when (instruction) {
                        0x00000073 -> { ecall(this); "ecall" }
                        0x00100073 -> throw EmulationException("breakpoint at ${hex(address)}")
                        0x30200073 -> { next = target(csrs[MEPC]); "mret" }
                        else -> illegal()
                    }
                    if (disassemble) text = name
                } else {
                    if (funct3 == 4) illegal()
                    val csr = instruction ushr 20
                    val old = csrs[csr]
                    val operand = if (funct3 and 4 != 0) rs1.toLong() else a
                    val name = when (funct3 and 3) {
                        1 -> { csrs[csr] = operand; "csrrw" }
                        2 -> { if (rs1 != 0) csrs[csr] = old or operand; "csrrs" }
                        3 -> { if (rs1 != 0) csrs[csr] = old and operand.inv(); "csrrc" }
                        else -> illegal()
                    }
                    result = old
                    if (disassemble) text = "$name${if (funct3 and 4 != 0) "i" else ""} x$rd, 0x${csr.toString(16)}, ${if (funct3 and 4 != 0) rs1.toString() else "x$rs1"}"
                }
            }
            else -> illegal()
        }
        if (rd != 0 && result != null) registers[rd] = result
        registers[0] = 0
        pc = next
        return text
    }

    private fun signExtend(value: Int, bits: Int): Long = ((value shl (32 - bits)) shr (32 - bits)).toLong()
    private fun bit(value: Boolean): Long = if (value) 1 else 0
    private fun hex(value: Long): String = "0x${value.toULong().toString(16)}"

    companion object {
        private const val MEPC = 0x341
    }
}
