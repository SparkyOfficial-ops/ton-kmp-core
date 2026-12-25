package ton.core

import ton.core.util.Sha256

enum class CellType {
    ORDINARY,
    PRUNED_BRANCH,
    LIBRARY,
    MERKLE_PROOF,
    MERKLE_UPDATE
}

/**
 * Immutable TON TVM Cell holding up to 1023 bits and up to 4 child references.
 *
 * Only ordinary cells are currently supported.
 */
class Cell(
    val bits: BitString = BitString.EMPTY,
    refs: List<Cell> = emptyList(),
    val type: CellType = CellType.ORDINARY
) {
    val refs: List<Cell> = refs.toList()

    init {
        if (type != CellType.ORDINARY) {
            throw UnsupportedOperationException("Exotic cells are not supported yet (cellType=$type)")
        }
        require(bits.length <= MAX_BITS) {
            "Cell bit length ${bits.length} exceeds maximum $MAX_BITS"
        }
        require(this.refs.size <= MAX_REFS) {
            "Cell ref count ${this.refs.size} exceeds maximum $MAX_REFS"
        }
    }

    private val cachedDepth: Int = if (this.refs.isEmpty()) 0 else 1 + this.refs.maxOf { it.depth() }
    private val cachedHash: ByteArray by lazy { computeHash() }
    private val cachedHashCode: Int by lazy { cachedHash.contentHashCode() }

    val isExotic: Boolean get() = type != CellType.ORDINARY

    fun beginParse(): CellSlice = CellSlice(this)

    fun depth(): Int = cachedDepth

    /**
     * Computes the standard TON representation hash (SHA-256) for ordinary cells.
     * The result is cached per immutable [Cell] instance.
     */
    fun hash(): ByteArray = cachedHash.copyOf()

    private fun computeHash(): ByteArray {
        val d1 = refs.size.toByte()
        val d2 = ((bits.length / 8) + ((bits.length + 7) / 8)).toByte()
        val augmented = bits.toAugmentedByteArray()

        val totalSize = 2 + augmented.size + refs.size * (2 + 32)
        val repr = ByteArray(totalSize)
        var pos = 0
        repr[pos++] = d1
        repr[pos++] = d2
        augmented.copyInto(repr, pos)
        pos += augmented.size

        for (ref in refs) {
            val refDepth = ref.cachedDepth
            repr[pos++] = ((refDepth ushr 8) and 0xFF).toByte()
            repr[pos++] = (refDepth and 0xFF).toByte()
        }
        for (ref in refs) {
            val refHash = ref.cachedHash
            refHash.copyInto(repr, pos)
            pos += 32
        }

        return Sha256.digest(repr)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Cell) return false
        return cachedHash.contentEquals(other.cachedHash)
    }

    override fun hashCode(): Int = cachedHashCode

    override fun toString(): String =
        "Cell(bits=${bits.length}, refs=${refs.size}, data=${bits.toHex()})"

    companion object {
        const val MAX_BITS = 1023
        const val MAX_REFS = 4
        val EMPTY = Cell()

        fun build(block: CellBuilder.() -> Unit): Cell = CellBuilder().apply(block).endCell()
    }
}
