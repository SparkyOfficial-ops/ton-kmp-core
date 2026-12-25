package ton.core

import ton.core.util.Base64Codec
import ton.core.util.Crc32c
import ton.core.util.Hex

/**
 * Single-root Bag of Cells (BoC) serializer and deserializer (`0xb5ee9c72`).
 *
 * Supports ordinary cells, topological deduplication, optional CRC32C checksums,
 * Base64, and Hex encoding. Multi-root BoCs, cache bits, and exotic cells are not supported yet.
 */
object Boc {
    private const val MAGIC_GENERIC = 0xB5EE9C72.toInt()

    fun serialize(root: Cell, hasCrc32c: Boolean = false): ByteArray {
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
        val crcSize = if (hasCrc32c) 4 else 0
        val out = ByteArray(headerSize + totalCellsSize + crcSize)
        var pos = 0

        // Magic: 0xb5ee9c72
        out[pos++] = 0xB5.toByte()
        out[pos++] = 0xEE.toByte()
        out[pos++] = 0x9C.toByte()
        out[pos++] = 0x72.toByte()

        // has_idx=0, has_crc32c, has_cache_bits=0, flags=0, size_bytes=refSizeBytes
        val flags = (if (hasCrc32c) 0x40 else 0) or (refSizeBytes and 0x07)
        out[pos++] = flags.toByte()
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

        if (hasCrc32c) {
            val crc = Crc32c.compute(out, 0, pos)
            out[pos++] = (crc and 0xFF).toByte()
            out[pos++] = ((crc ushr 8) and 0xFF).toByte()
            out[pos++] = ((crc ushr 16) and 0xFF).toByte()
            out[pos++] = ((crc ushr 24) and 0xFF).toByte()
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
            throw UnsupportedOperationException("BoC cache bits are not supported yet")
        }

        val offBytes = bytes[pos++].toInt() and 0xFF
        require(offBytes in 1..8) { "Invalid BoC off_bytes: $offBytes" }

        val headerFieldsLen = 3L * sizeBytes + offBytes
        require(pos.toLong() + headerFieldsLen <= bytes.size.toLong()) {
            "Truncated BoC header: need ${pos.toLong() + headerFieldsLen} bytes, got ${bytes.size}"
        }

        val cellsCountLong = readUintBELong(bytes, pos, sizeBytes); pos += sizeBytes
        val rootsCountLong = readUintBELong(bytes, pos, sizeBytes); pos += sizeBytes
        val absentCountLong = readUintBELong(bytes, pos, sizeBytes); pos += sizeBytes
        val totCellsSizeLong = readUintBELong(bytes, pos, offBytes); pos += offBytes

        if (rootsCountLong != 1L) {
            throw UnsupportedOperationException("Multi-root BoC is not supported yet (roots=$rootsCountLong)")
        }
        if (absentCountLong != 0L) {
            throw UnsupportedOperationException("Absent cells in BoC are not supported (absent=$absentCountLong)")
        }

        require(cellsCountLong in 1L..Int.MAX_VALUE.toLong()) {
            "Invalid BoC cells count: $cellsCountLong"
        }
        val cellsCount = cellsCountLong.toInt()

        require(totCellsSizeLong in 0L..Int.MAX_VALUE.toLong()) {
            "Invalid BoC tot_cells_size: $totCellsSizeLong"
        }

        require(pos.toLong() + sizeBytes <= bytes.size.toLong()) {
            "Truncated BoC root index at offset $pos"
        }
        val rootIndexLong = readUintBELong(bytes, pos, sizeBytes); pos += sizeBytes
        require(rootIndexLong in 0L until cellsCountLong) {
            "Invalid BoC root index $rootIndexLong (cellsCount=$cellsCount)"
        }
        val rootIndex = rootIndexLong.toInt()

        if (hasIdx) {
            // Skip index table because cells are parsed sequentially
            val idxSize = cellsCountLong * offBytes.toLong()
            require(idxSize >= 0L && pos.toLong() + idxSize <= bytes.size.toLong()) {
                "Truncated BoC index table: expected $idxSize bytes at offset $pos, total ${bytes.size}"
            }
            pos += idxSize.toInt()
        }

        val cellsEndLong = pos.toLong() + totCellsSizeLong
        require(cellsEndLong <= bytes.size.toLong()) {
            "Truncated BoC cell data: expected end at $cellsEndLong, got ${bytes.size}"
        }
        val cellsEnd = cellsEndLong.toInt()

        if (hasCrc32c) {
            require(bytes.size >= cellsEnd + 4) { "BoC missing trailing CRC32C bytes" }
            val expectedCrc = (bytes[cellsEnd].toInt() and 0xFF) or
                ((bytes[cellsEnd + 1].toInt() and 0xFF) shl 8) or
                ((bytes[cellsEnd + 2].toInt() and 0xFF) shl 16) or
                ((bytes[cellsEnd + 3].toInt() and 0xFF) shl 24)
            val actualCrc = Crc32c.compute(bytes, 0, cellsEnd)
            require(actualCrc == expectedCrc) {
                "BoC CRC32C mismatch: expected 0x${expectedCrc.toUInt().toString(16)}, got 0x${actualCrc.toUInt().toString(16)}"
            }
        }

        data class RawCell(val bits: BitString, val refIndices: IntArray)

        val rawCells = ArrayList<RawCell>(cellsCount)
        repeat(cellsCount) { cellIdx ->
            require(pos + 2 <= cellsEnd) {
                "Truncated BoC cell $cellIdx descriptors at offset $pos (cellsEnd=$cellsEnd)"
            }
            val d1 = bytes[pos++].toInt() and 0xFF
            val d2 = bytes[pos++].toInt() and 0xFF

            val refsCount = d1 and 0x07
            val isExotic = (d1 and 0x08) != 0
            val hasHashes = (d1 and 0x10) != 0

            if (isExotic || hasHashes) {
                throw UnsupportedOperationException(
                    "Exotic cells are not supported yet (cellIndex=$cellIdx, isExotic=$isExotic, hasHashes=$hasHashes)"
                )
            }
            require(refsCount <= Cell.MAX_REFS) {
                "Invalid BoC cell $cellIdx ref count: $refsCount"
            }

            val dataByteLen = (d2 ushr 1) + (d2 and 1)
            val hasCompletionTag = (d2 and 1) != 0
            require(pos.toLong() + dataByteLen <= cellsEnd.toLong()) {
                "Truncated BoC cell $cellIdx data: need $dataByteLen bytes at $pos (cellsEnd=$cellsEnd)"
            }
            val dataBytes = bytes.copyOfRange(pos, pos + dataByteLen)
            pos += dataByteLen

            val refsTotalBytes = refsCount.toLong() * sizeBytes.toLong()
            require(pos.toLong() + refsTotalBytes <= cellsEnd.toLong()) {
                "Truncated BoC cell $cellIdx refs: need $refsTotalBytes bytes at $pos (cellsEnd=$cellsEnd)"
            }
            val refIndices = IntArray(refsCount) {
                val idxLong = readUintBELong(bytes, pos, sizeBytes)
                pos += sizeBytes
                require(idxLong in 0L until cellsCountLong) {
                    "Invalid BoC ref index $idxLong in cell $cellIdx (cellsCount=$cellsCount)"
                }
                idxLong.toInt()
            }

            val bitString = BitString.fromAugmentedBytes(dataBytes, hasCompletionTag)
            rawCells.add(RawCell(bitString, refIndices))
        }

        require(pos == cellsEnd) {
            "BoC cell data length mismatch: parsed to $pos, expected $cellsEnd"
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

    fun toBase64(root: Cell, hasCrc32c: Boolean = false): String =
        Base64Codec.encode(serialize(root, hasCrc32c = hasCrc32c), urlSafe = false)

    fun toHex(root: Cell, hasCrc32c: Boolean = false): String =
        Hex.encode(serialize(root, hasCrc32c = hasCrc32c))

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

    private fun readUintBELong(source: ByteArray, offset: Int, byteCount: Int): Long {
        var result = 0L
        for (i in 0 until byteCount) {
            result = (result shl 8) or (source[offset + i].toLong() and 0xFFL)
        }
        return result
    }
}

fun Cell.toBoc(hasCrc32c: Boolean = false): ByteArray = Boc.serialize(this, hasCrc32c = hasCrc32c)
fun Cell.toBocBase64(hasCrc32c: Boolean = false): String = Boc.toBase64(this, hasCrc32c = hasCrc32c)
fun Cell.toBocHex(hasCrc32c: Boolean = false): String = Boc.toHex(this, hasCrc32c = hasCrc32c)
