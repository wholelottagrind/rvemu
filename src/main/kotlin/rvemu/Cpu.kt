package rvemu

class Cpu(val memory: Memory, var pc: Long, val ecall: (Cpu) -> Unit) {
    val registers = LongArray(32)
    private val csrs = LongArray(4096)

    fun step() {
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
        fun illegal(): Nothing = throw EmulationException("illegal instruction 0x${instruction.toUInt().toString(16)} at ${hex(address)}")
        fun target(value: Long): Long {
            if (value and 3L != 0L) throw EmulationException("misaligned branch target: ${hex(value)}")
            return value
        }
        when (opcode) {
            0x37 -> result = (instruction and -4096).toLong()
            0x17 -> result = address + (instruction and -4096).toLong()
            0x6f -> {
                val offset = signExtend(((instruction ushr 31) shl 20) or ((instruction ushr 12 and 255) shl 12) or
                    ((instruction ushr 20 and 1) shl 11) or ((instruction ushr 21 and 1023) shl 1), 21)
                next = target(address + offset); result = address + 4
            }
            0x67 -> {
                if (funct3 != 0) illegal()
                next = target((a + immediate) and -2L); result = address + 4
            }
            0x63 -> {
                val offset = signExtend(((instruction ushr 31) shl 12) or ((instruction ushr 7 and 1) shl 11) or
                    ((instruction ushr 25 and 63) shl 5) or ((instruction ushr 8 and 15) shl 1), 13)
                val taken = when (funct3) {
                    0 -> a == b
                    1 -> a != b
                    4 -> a < b
                    5 -> a >= b
                    6 -> java.lang.Long.compareUnsigned(a, b) < 0
                    7 -> java.lang.Long.compareUnsigned(a, b) >= 0
                    else -> illegal()
                }
                if (taken) next = target(address + offset)
            }
            0x03 -> {
                val location = a + immediate
                when (funct3) {
                    0 -> result = memory.read8(location).toByte().toLong()
                    1 -> result = memory.read16(location).toShort().toLong()
                    2 -> result = memory.read32(location).toLong()
                    3 -> result = memory.read64(location)
                    4 -> result = memory.read8(location).toLong()
                    5 -> result = memory.read16(location).toLong()
                    6 -> result = memory.read32(location).toLong() and 0xffffffffL
                    else -> illegal()
                }
            }
            0x23 -> {
                val offset = signExtend((instruction ushr 25 shl 5) or (instruction ushr 7 and 31), 12)
                val location = a + offset
                when (funct3) {
                    0 -> memory.write8(location, b.toInt())
                    1 -> memory.write16(location, b.toInt())
                    2 -> memory.write32(location, b.toInt())
                    3 -> memory.write64(location, b)
                    else -> illegal()
                }
            }
            0x13 -> {
                val shift = rs2 or ((funct7 and 1) shl 5)
                when (funct3) {
                    0 -> result = a + immediate
                    2 -> result = bit(a < immediate)
                    3 -> result = bit(java.lang.Long.compareUnsigned(a, immediate) < 0)
                    4 -> result = a xor immediate
                    6 -> result = a or immediate
                    7 -> result = a and immediate
                    1 -> { if (funct7 ushr 1 != 0) illegal(); result = a shl shift }
                    5 -> when (funct7 ushr 1) {
                        0 -> result = a ushr shift
                        16 -> result = a shr shift
                        else -> illegal()
                    }
                    else -> illegal()
                }
            }
            0x1b -> {
                when (funct3) {
                    0 -> result = (a + immediate).toInt().toLong()
                    1 -> { if (funct7 != 0) illegal(); result = (a.toInt() shl rs2).toLong() }
                    5 -> when (funct7) {
                        0 -> result = (a.toInt() ushr rs2).toLong()
                        32 -> result = (a.toInt() shr rs2).toLong()
                        else -> illegal()
                    }
                    else -> illegal()
                }
            }
            0x33 -> {
                if (funct7 == 1) {
                    when (funct3) {
                        0 -> result = a * b
                        1 -> result = Math.multiplyHigh(a, b)
                        2 -> result = Math.multiplyHigh(a, b) + if (b < 0) a else 0
                        3 -> result = Math.multiplyHigh(a, b) + (if (a < 0) b else 0) + (if (b < 0) a else 0)
                        4 -> result = if (b == 0L) -1 else if (a == Long.MIN_VALUE && b == -1L) a else a / b
                        5 -> result = if (b == 0L) -1 else java.lang.Long.divideUnsigned(a, b)
                        6 -> result = if (b == 0L) a else if (a == Long.MIN_VALUE && b == -1L) 0 else a % b
                        7 -> result = if (b == 0L) a else java.lang.Long.remainderUnsigned(a, b)
                        else -> illegal()
                    }
                } else {
                    when (funct3) {
                        0 -> when (funct7) { 0 -> result = a + b; 32 -> result = a - b; else -> illegal() }
                        1 -> { if (funct7 != 0) illegal(); result = a shl (b.toInt() and 63) }
                        2 -> { if (funct7 != 0) illegal(); result = bit(a < b) }
                        3 -> { if (funct7 != 0) illegal(); result = bit(java.lang.Long.compareUnsigned(a, b) < 0) }
                        4 -> { if (funct7 != 0) illegal(); result = a xor b }
                        5 -> when (funct7) { 0 -> result = a ushr (b.toInt() and 63); 32 -> result = a shr (b.toInt() and 63); else -> illegal() }
                        6 -> { if (funct7 != 0) illegal(); result = a or b }
                        7 -> { if (funct7 != 0) illegal(); result = a and b }
                        else -> illegal()
                    }
                }
            }
            0x3b -> {
                val left = a.toInt()
                val right = b.toInt()
                if (funct7 == 1) {
                    when (funct3) {
                        0 -> result = (left * right).toLong()
                        4 -> result = (if (right == 0) -1 else if (left == Int.MIN_VALUE && right == -1) left else left / right).toLong()
                        5 -> result = (if (right == 0) -1 else Integer.divideUnsigned(left, right)).toLong()
                        6 -> result = (if (right == 0) left else if (left == Int.MIN_VALUE && right == -1) 0 else left % right).toLong()
                        7 -> result = (if (right == 0) left else Integer.remainderUnsigned(left, right)).toLong()
                        else -> illegal()
                    }
                } else {
                    when (funct3) {
                        0 -> when (funct7) { 0 -> result = (left + right).toLong(); 32 -> result = (left - right).toLong(); else -> illegal() }
                        1 -> { if (funct7 != 0) illegal(); result = (left shl (right and 31)).toLong() }
                        5 -> when (funct7) { 0 -> result = (left ushr (right and 31)).toLong(); 32 -> result = (left shr (right and 31)).toLong(); else -> illegal() }
                        else -> illegal()
                    }
                }
            }
            0x0f -> {
                if (funct3 > 1) illegal()
            }
            0x73 -> {
                if (funct3 == 0) {
                    when (instruction) {
                        0x00000073 -> ecall(this)
                        0x00100073 -> throw EmulationException("breakpoint at ${hex(address)}")
                        0x30200073 -> next = target(csrs[0x341])
                        else -> illegal()
                    }
                } else {
                    if (funct3 == 4) illegal()
                    val csr = instruction ushr 20
                    val old = csrs[csr]
                    val operand = if (funct3 and 4 != 0) rs1.toLong() else a
                    when (funct3 and 3) {
                        1 -> csrs[csr] = operand
                        2 -> if (rs1 != 0) csrs[csr] = old or operand
                        3 -> if (rs1 != 0) csrs[csr] = old and operand.inv()
                        else -> illegal()
                    }
                    result = old
                }
            }
            else -> illegal()
        }
        if (rd != 0 && result != null) registers[rd] = result
        registers[0] = 0
        pc = next
    }

    private fun signExtend(value: Int, bits: Int): Long = ((value shl (32 - bits)) shr (32 - bits)).toLong()
    private fun bit(value: Boolean): Long = if (value) 1 else 0
    private fun hex(value: Long): String = "0x${value.toULong().toString(16)}"
}
