package rvemu

class Cpu(val memory: Memory, var pc: Long) {
    val registers = LongArray(32)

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
        when (opcode) {
            0x37 -> result = (instruction and -4096).toLong()
            0x17 -> result = address + (instruction and -4096).toLong()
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
            0x3b -> {
                val left = a.toInt()
                val right = b.toInt()
                when (funct3) {
                    0 -> when (funct7) { 0 -> result = (left + right).toLong(); 32 -> result = (left - right).toLong(); else -> illegal() }
                    1 -> { if (funct7 != 0) illegal(); result = (left shl (right and 31)).toLong() }
                    5 -> when (funct7) { 0 -> result = (left ushr (right and 31)).toLong(); 32 -> result = (left shr (right and 31)).toLong(); else -> illegal() }
                    else -> illegal()
                }
            }
            else -> illegal()
        }
        if (rd != 0 && result != null) registers[rd] = result
        registers[0] = 0
        pc = next
    }

    private fun bit(value: Boolean): Long = if (value) 1 else 0
    private fun hex(value: Long): String = "0x${value.toULong().toString(16)}"
}
