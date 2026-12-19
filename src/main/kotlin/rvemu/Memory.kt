package rvemu

class Memory(private val enforcePermissions: Boolean = true) {
    private class Page(var permissions: Int, var bytes: ByteArray? = null)
    private val pages = HashMap<Long, Page>()

    fun map(address: Long, size: Long, readable: Boolean = true, writable: Boolean = true, executable: Boolean = true) {
        checkAddressRange(address, size)
        if (size == 0L) return
        if (size > MAX_MAPPING) throw EmulationException("memory mapping exceeds 256 MiB")
        val first = address ushr PAGE_SHIFT
        val last = (address + size - 1) ushr PAGE_SHIFT
        var missing = 0L
        for (key in first..last) if (key !in pages) missing++
        if (pages.size + missing > MAX_PAGES) throw EmulationException("guest memory limit exceeded")
        val permissions = (if (readable) READ else 0) or (if (writable) WRITE else 0) or (if (executable) EXECUTE else 0)
        for (key in first..last) {
            val old = pages[key]
            if (old == null) pages[key] = Page(permissions) else old.permissions = old.permissions or permissions
        }
    }

    fun checkRange(address: Long, size: Long, write: Boolean = false) = validate(address, size, if (write) WRITE else READ)

    fun unmap(address: Long, size: Long) {
        checkAddressRange(address, size)
        if (address and PAGE_MASK != 0L || size and PAGE_MASK != 0L) throw EmulationException("unmap requires complete pages")
        if (size == 0L) return
        val first = address ushr PAGE_SHIFT
        val last = (address + size - 1) ushr PAGE_SHIFT
        pages.keys.removeIf { it >= first && it <= last }
    }

    fun read8(address: Long): Int = byteAt(address, READ)
    fun read16(address: Long): Int = readValue(address, 2, READ).toInt()
    fun read32(address: Long): Int = readValue(address, 4, READ).toInt()
    fun read64(address: Long): Long = readValue(address, 8, READ)
    fun fetch32(address: Long): Int = readValue(address, 4, EXECUTE).toInt()
    fun write8(address: Long, value: Int) = writeValue(address, value.toLong(), 1)
    fun write16(address: Long, value: Int) = writeValue(address, value.toLong(), 2)
    fun write32(address: Long, value: Int) = writeValue(address, value.toLong(), 4)
    fun write64(address: Long, value: Long) = writeValue(address, value, 8)

    fun readBytes(address: Long, count: Int): ByteArray {
        validate(address, count.toLong(), READ)
        return ByteArray(count) { byteAt(address + it, READ).toByte() }
    }

    fun writeBytes(address: Long, bytes: ByteArray) {
        validate(address, bytes.size.toLong(), WRITE)
        copyBytes(address, bytes)
    }

    internal fun initializeBytes(address: Long, bytes: ByteArray) {
        validate(address, bytes.size.toLong(), 0)
        copyBytes(address, bytes)
    }

    internal fun zero(address: Long, size: Long) {
        validate(address, size, 0)
        var offset = 0L
        while (offset < size) {
            val at = address + offset
            val within = (at and PAGE_MASK).toInt()
            val length = minOf(PAGE_SIZE - within.toLong(), size - offset).toInt()
            pages.getValue(at ushr PAGE_SHIFT).bytes?.fill(0, within, within + length)
            offset += length
        }
    }

    private fun copyBytes(address: Long, bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val at = address + offset
            val page = pages.getValue(at ushr PAGE_SHIFT)
            val data = page.bytes ?: ByteArray(PAGE_SIZE).also { page.bytes = it }
            val within = (at and PAGE_MASK).toInt()
            val length = minOf(PAGE_SIZE - within, bytes.size - offset)
            bytes.copyInto(data, within, offset, offset + length)
            offset += length
        }
    }

    private fun readValue(address: Long, size: Int, permission: Int): Long {
        validate(address, size.toLong(), permission)
        var value = 0L
        for (i in 0 until size) value = value or (byteAt(address + i, permission).toLong() shl (8 * i))
        return value
    }

    private fun writeValue(address: Long, value: Long, size: Int) {
        validate(address, size.toLong(), WRITE)
        for (i in 0 until size) {
            val at = address + i
            val page = pages.getValue(at ushr PAGE_SHIFT)
            val data = page.bytes ?: ByteArray(PAGE_SIZE).also { page.bytes = it }
            data[(at and PAGE_MASK).toInt()] = (value ushr (8 * i)).toByte()
        }
    }

    private fun byteAt(address: Long, permission: Int): Int {
        val page = checkedPage(address, permission)
        return page.bytes?.get((address and PAGE_MASK).toInt())?.toInt()?.and(255) ?: 0
    }

    private fun validate(address: Long, size: Long, permission: Int) {
        checkAddressRange(address, size)
        if (size == 0L) return
        val first = address ushr PAGE_SHIFT
        val last = (address + size - 1) ushr PAGE_SHIFT
        for (key in first..last) checkedPage(key shl PAGE_SHIFT, permission)
    }

    private fun checkedPage(address: Long, permission: Int): Page {
        val page = pages[address ushr PAGE_SHIFT]
            ?: throw EmulationException("unmapped memory at 0x${address.toULong().toString(16)}")
        if (enforcePermissions && page.permissions and permission != permission) {
            throw EmulationException("memory permission denied at 0x${address.toULong().toString(16)}")
        }
        return page
    }

    private fun checkAddressRange(address: Long, size: Long) {
        if (size < 0 || (size > 0 && java.lang.Long.compareUnsigned(address + size - 1, address) < 0)) {
            throw EmulationException("memory range overflows address space")
        }
    }

    companion object {
        const val PAGE_SIZE = 4096
        const val PAGE_SHIFT = 12
        const val PAGE_MASK = PAGE_SIZE - 1L
        private const val READ = 1
        private const val WRITE = 2
        private const val EXECUTE = 4
        private const val MAX_MAPPING = 256L * 1024 * 1024
        private const val MAX_PAGES = 262144L
    }
}
