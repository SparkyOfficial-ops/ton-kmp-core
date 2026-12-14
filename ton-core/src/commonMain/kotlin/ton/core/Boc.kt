package ton.core

import ton.core.util.Base64Codec
import ton.core.util.Hex

/**
 * Basic single-root Bag of Cells (BoC) serializer & deserializer (`0xb5ee9c72`).
 *
 * Supports ordinary cells, topological deduplication, Base64 and Hex.
 * Multi-root BoCs, cache bits, and exotic cells are intentionally left as TODO.
 */
object Boc {
    private const val MAGIC_GENERIC = 0xB5EE9C72.toInt()

    fun serialize(root: Cell): ByteArray {
        val orderedCells = collectTopological(root)
        val cellIndexByHash = HashMap<String, Int>(orderedCells.size)
        orderedCells.forEachIndexed { idx, cell ->
            cellIndexByHash[Hex.encode(cell.hash())] = idx
        }

        val refSizeBytes = minBytesFor(orderedCells.size)
        val serializedCells = orderedCells.map { cell ->
            serializeSingleCell(cell, cellIndexByHash, refSizeBytes)
        }
        val totalCellsSize = serializedCells.sumOf { it.size }
        val offsetSizeBytes = minBytesFor(totalCellsSize)

        val headerSize = 4 + 1 + 1 + (3 * refSizeBytes) + offsetSizeBytes + refSizeBytes
        val out = ByteArray(headerSize + totalCellsSize)
        var pos = 0

        // Magic: 0xb5ee9c72
        out[pos++] = 0xB5.toByte()
        out[pos++] = 0xEE.toByte()
        out[pos++] = 0x9C.toByte()
        out[pos++] = 0x72.toByte()

        // has_idx=0, has_crc32c=0, has_cache_bits=0, flags=0, size_bytes=refSizeBytes
        out[pos++] = (refSizeBytes and 0x07).toByte()
        out[pos++] = (offsetSizeBytes and 0xFF).toByte()

        pos = writeUintBE(out, pos, orderedCells.size, refSizeBytes) // cells
        pos = writeUintBE(out, pos, 1, refSizeBytes)                 // roots = 1
        pos = writeUintBE(out, pos, 0, refSizeBytes)                 // absent = 0
        pos = writeUintBE(out, pos, totalCellsSize, offsetSizeBytes) // tot_cells_size
        pos = writeUintBE(out, pos, 0, refSizeBytes)                 // root[0] = 0

        for (cellBytes in serializedCells) {
            cellBytes.copyInto(out, pos)
            pos += cellBytes.size
        }

        return out
    }

    fun deserialize(bytes: ByteArray): Cell {
        require(bytes.size >= 10) { "BoC payload is too short (${bytes.size} bytes)" }

        var pos = 0
        val magic = ((bytes[pos++].toInt() and 0xFF) shl 24) or
            ((bytes[pos++].toInt() and 0xFF) shl 16) or
            ((bytes[pos++].toInt() and 0xFF) shl 8) or
            (bytes[pos++].toInt() and 0xFF)
        require(magic == MAGIC_GENERIC) {
            "Unsupported BoC magic: 0x${magic.toUInt().toString(16)} (only 0xb5ee9c72 is supported)"
        }

        val flagsByte = bytes[pos++].toInt() and 0xFF
        val hasIdx = (flagsByte and 0x80) != 0
        val hasCrc32c = (flagsByte and 0x40) != 0
        val hasCacheBits = (flagsByte and 0x20) != 0
        val sizeBytes = flagsByte and 0x07
        require(sizeBytes in 1..4) { "Invalid BoC size_bytes: $sizeBytes" }

        if (hasCacheBits) {
            throw NotImplementedError("someday")
        }

        val offBytes = bytes[pos++].toInt() and 0xFF
        require(offBytes in 1..8) { "Invalid BoC off_bytes: $offBytes" }

        val cellsCount = readUintBE(bytes, pos, sizeBytes); pos += sizeBytes
        val rootsCount = readUintBE(bytes, pos, sizeBytes); pos += sizeBytes
        val absentCount = readUintBE(bytes, pos, sizeBytes); pos += sizeBytes
        val totCellsSize = readUintBE(bytes, pos, offBytes); pos += offBytes

        if (rootsCount != 1) {
            throw NotImplementedError("someday")
        }
        if (absentCount != 0) {
            throw UnsupportedOperationException("Too exotic for me")
        }

        val rootIndex = readUintBE(bytes, pos, sizeBytes); pos += sizeBytes

        if (hasIdx) {
            // Skip index table — we parse cells sequentially anyway
            pos += cellsCount * offBytes
        }

        val cellsEnd = pos + totCellsSize
        require(cellsEnd <= bytes.size) {
            "Truncated BoC cell data: expected end at $cellsEnd, got ${bytes.size}"
        }

        data class RawCell(val bits: BitString, val refIndices: IntArray)

        val rawCells = ArrayList<RawCell>(cellsCount)
        repeat(cellsCount) {
            val d1 = bytes[pos++].toInt() and 0xFF
            val d2 = bytes[pos++].toInt() and 0xFF

            val refsCount = d1 and 0x07
            val isExotic = (d1 and 0x08) != 0
            val hasHashes = (d1 and 0x10) != 0

            if (isExotic || hasHashes) {
                throw UnsupportedOperationException("Too exotic for me")
            }

            val dataByteLen = (d2 ushr 1) + (d2 and 1)
            val hasCompletionTag = (d2 and 1) != 0
            val dataBytes = bytes.copyOfRange(pos, pos + dataByteLen)
            pos += dataByteLen

            val refIndices = IntArray(refsCount) {
                val idx = readUintBE(bytes, pos, sizeBytes)
                pos += sizeBytes
                idx
            }

            val bitString = BitString.fromAugmentedBytes(dataBytes, hasCompletionTag)
            rawCells.add(RawCell(bitString, refIndices))
        }

        if (hasCrc32c) {
            // CRC32C trailing 4 bytes present; skip validation for now
            require(bytes.size >= cellsEnd + 4) { "BoC missing trailing CRC32C bytes" }
        }

        val built = arrayOfNulls<Cell>(cellsCount)
        for (i in cellsCount - 1 downTo 0) {
            val raw = rawCells[i]
            val childRefs = raw.refIndices.map { refIdx ->
                built[refIdx] ?: throw IllegalStateException(
                    "Non-topological BoC cell order: cell $i references $refIdx"
                )
            }
            built[i] = Cell(bits = raw.bits, refs = childRefs, type = CellType.ORDINARY)
        }

        return built[rootIndex] ?: throw IllegalStateException("Root cell index $rootIndex not found")
    }

    fun toBase64(root: Cell): String = Base64Codec.encode(serialize(root), urlSafe = false)

    fun toHex(root: Cell): String = Hex.encode(serialize(root))

    fun fromBase64(base64: String): Cell = deserialize(Base64Codec.decode(base64))

    fun fromHex(hex: String): Cell = deserialize(Hex.decode(hex))

    private fun serializeSingleCell(
        cell: Cell,
        indexByHash: Map<String, Int>,
        refSizeBytes: Int
    ): ByteArray {
        val d1 = cell.refs.size.toByte()
        val d2 = ((cell.bits.length / 8) + ((cell.bits.length + 7) / 8)).toByte()
        val data = cell.bits.toAugmentedByteArray()

        val out = ByteArray(2 + data.size + cell.refs.size * refSizeBytes)
        var pos = 0
        out[pos++] = d1
        out[pos++] = d2
        data.copyInto(out, pos)
        pos += data.size

        for (ref in cell.refs) {
            val refIdx = indexByHash.getValue(Hex.encode(ref.hash()))
            pos = writeUintBE(out, pos, refIdx, refSizeBytes)
        }
        return out
    }

    /**
     * Collects unique cells in topological order (every parent appears before its children).
     */
    private fun collectTopological(root: Cell): List<Cell> {
        val visited = LinkedHashMap<String, Cell>()
        val postOrder = mutableListOf<Cell>()

        fun dfs(cell: Cell) {
            val key = Hex.encode(cell.hash())
            if (key in visited) return
            visited[key] = cell
            for (ref in cell.refs) {
                dfs(ref)
            }
            postOrder.add(cell)
        }

        dfs(root)
        return postOrder.asReversed()
    }

    private fun minBytesFor(value: Int): Int = when {
        value < (1 shl 8) -> 1
        value < (1 shl 16) -> 2
        value < (1 shl 24) -> 3
        else -> 4
    }

    private fun writeUintBE(target: ByteArray, offset: Int, value: Int, byteCount: Int): Int {
        for (i in 0 until byteCount) {
            val shift = (byteCount - 1 - i) * 8
            target[offset + i] = ((value ushr shift) and 0xFF).toByte()
        }
        return offset + byteCount
    }

    private fun readUintBE(source: ByteArray, offset: Int, byteCount: Int): Int {
        var result = 0
        for (i in 0 until byteCount) {
            result = (result shl 8) or (source[offset + i].toInt() and 0xFF)
        }
        return result
    }
}

fun Cell.toBoc(): ByteArray = Boc.serialize(this)
fun Cell.toBocBase64(): String = Boc.toBase64(this)
fun Cell.toBocHex(): String = Boc.toHex(this)
