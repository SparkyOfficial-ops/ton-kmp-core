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
 * Fundamental TON TVM Cell (up to 1023 bits and 4 child references).
 *
 * Exotic cells (PrunedBranch, MerkleProof, Library, MerkleUpdate) are intentionally unsupported.
 */
class Cell(
    val bits: BitString = BitString.EMPTY,
    val refs: List<Cell> = emptyList(),
    val type: CellType = CellType.ORDINARY
) {
    init {
        if (type != CellType.ORDINARY) {
            throw UnsupportedOperationException("Too exotic for me")
        }
        require(bits.length <= MAX_BITS) {
            "Cell bit length ${bits.length} exceeds maximum $MAX_BITS"
        }
        require(refs.size <= MAX_REFS) {
            "Cell ref count ${refs.size} exceeds maximum $MAX_REFS"
        }
    }

    val isExotic: Boolean get() = type != CellType.ORDINARY

    fun beginParse(): CellSlice = CellSlice(this)

    fun depth(): Int {
        if (refs.isEmpty()) return 0
        return 1 + refs.maxOf { it.depth() }
    }

    /**
     * Computes standard TON representation hash (SHA-256) for ordinary cells.
     */
    fun hash(): ByteArray {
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
            val refDepth = ref.depth()
            repr[pos++] = ((refDepth ushr 8) and 0xFF).toByte()
            repr[pos++] = (refDepth and 0xFF).toByte()
        }
        for (ref in refs) {
            val refHash = ref.hash()
            refHash.copyInto(repr, pos)
            pos += 32
        }

        return Sha256.digest(repr)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Cell) return false
        return hash().contentEquals(other.hash())
    }

    override fun hashCode(): Int = hash().contentHashCode()

    override fun toString(): String =
        "Cell(bits=${bits.length}, refs=${refs.size}, data=${bits.toHex()})"

    companion object {
        const val MAX_BITS = 1023
        const val MAX_REFS = 4
        val EMPTY = Cell()

        fun build(block: CellBuilder.() -> Unit): Cell = CellBuilder().apply(block).endCell()
    }
}
