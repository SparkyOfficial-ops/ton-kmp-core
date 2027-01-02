package ton.core

import ton.core.util.Hex

/**
 * Standard TON wallet contract versions (`v2r1` through `v5r1`) identified by code cell SHA-256 hash.
 */
enum class WalletVersion(val codeHashHex: String) {
    V2R1("5c9a5e68c108e18721a07c42f9956bfb39ad77ec6d624b60c576ec88eee65329"),
    V2R2("fe9530d3243853083ef2ef0b4c2908c0abf6fa1c31ea243aacaa5bf8c7d753f1"),
    V3R1("b61041a58a7980b946e8fb9e198e3c904d24799ffa36574ea4251c41a566f581"),
    V3R2("84dafa449f98a6987789ba232358072bc0f76dc4524002a5d0918b9a75d2d599"),
    V4R1("64dd54805522c5be8a9db59cea0105ccf0d08786ca79beb8cb79e880a8d7322d"),
    V4R2("feb5ff6820e2ff0d9483e7e0d62c817d846789fb4ae580c878866d959dabd5c0"),
    V5R1("20834b7b72b112147e1b2fb457b84e74d1a30f04f737d4f62a668e9552d2b72f");

    companion object {
        private val byCodeHashHex: Map<String, WalletVersion> = entries.associateBy { it.codeHashHex }

        fun fromCodeHash(codeHash: ByteArray): WalletVersion? {
            if (codeHash.size != 32) return null
            return byCodeHashHex[Hex.encode(codeHash)]
        }

        fun fromCodeHashHex(codeHashHex: String): WalletVersion? {
            return byCodeHashHex[codeHashHex.trim().lowercase()]
        }
    }
}

/**
 * Parsed TON standard wallet `StateInit` (`v2r1` to `v5r1`) with its extracted Ed25519 public key
 * and address-binding helpers for TonConnect `ton_proof` verification.
 */
class WalletStateInit(
    val cell: Cell,
    val code: Cell,
    val data: Cell,
    val version: WalletVersion,
    publicKey: ByteArray,
    val subwalletId: Long? = null
) {
    private val _publicKey: ByteArray = publicKey.copyOf()

    init {
        require(_publicKey.size == PUBLIC_KEY_SIZE) {
            "Wallet public key must be $PUBLIC_KEY_SIZE bytes, got ${_publicKey.size}"
        }
    }

    val publicKey: ByteArray
        get() = _publicKey.copyOf()

    val codeHash: ByteArray
        get() = code.hash()

    fun deriveAddress(
        workchain: Int = 0,
        bounceable: Boolean = true,
        testnetOnly: Boolean = false
    ): Address = Address(
        workchain = workchain,
        hashPart = cell.hash(),
        isBounceable = bounceable,
        isTestnetOnly = testnetOnly
    )

    /**
     * Returns true when this `StateInit` cell hash matches [address]'s 256-bit account hash.
     */
    fun matchesAddress(address: Address): Boolean = cell.hash().contentEquals(address.hashPart)

    /**
     * Returns true when [expectedPublicKey] matches the public key embedded in this wallet's data cell.
     */
    fun matchesPublicKey(expectedPublicKey: ByteArray): Boolean =
        expectedPublicKey.size == PUBLIC_KEY_SIZE && _publicKey.contentEquals(expectedPublicKey)

    companion object {
        const val PUBLIC_KEY_SIZE = 32

        fun parse(stateInitCell: Cell): WalletStateInit {
            val (code, data) = parseStateInitRefs(stateInitCell)
            val version = WalletVersion.fromCodeHash(code.hash())
                ?: throw IllegalArgumentException(
                    "Unsupported wallet code hash: ${Hex.encode(code.hash())}"
                )
            val (pubKey, subwalletId) = parseWalletData(version, data)
            return WalletStateInit(
                cell = stateInitCell,
                code = code,
                data = data,
                version = version,
                publicKey = pubKey,
                subwalletId = subwalletId
            )
        }

        fun parseOrNull(stateInitCell: Cell): WalletStateInit? = runCatching {
            parse(stateInitCell)
        }.getOrNull()

        fun fromBase64(stateInitBocBase64: String): WalletStateInit {
            val cell = Boc.fromBase64(stateInitBocBase64)
            return parse(cell)
        }

        fun fromBase64OrNull(stateInitBocBase64: String): WalletStateInit? = runCatching {
            fromBase64(stateInitBocBase64)
        }.getOrNull()

        fun extractPublicKey(stateInitCell: Cell): ByteArray? = parseOrNull(stateInitCell)?.publicKey

        /**
         * Extracts the 32-byte Ed25519 public key from standalone wallet [code] and [data] cells
         * (for example, `code_boc` and `data_boc` returned by TON Center `accountStates`).
         */
        fun extractPublicKey(code: Cell, data: Cell): ByteArray? {
            val version = WalletVersion.fromCodeHash(code.hash()) ?: return null
            return extractPublicKey(version, data)
        }

        /**
         * Extracts the 32-byte Ed25519 public key from a wallet [data] cell for a known [version].
         */
        fun extractPublicKey(version: WalletVersion, data: Cell): ByteArray? =
            runCatching { parseWalletData(version, data).first }.getOrNull()

        private fun parseStateInitRefs(stateInitCell: Cell): Pair<Cell, Cell> {
            val slice = stateInitCell.beginParse()
            if (slice.loadBit()) {
                slice.loadUint(5) // split_depth:(Maybe (## 5))
            }
            if (slice.loadBit()) {
                slice.loadBits(2) // special:(Maybe TickTock)
            }
            val code = slice.loadMaybeRef()
                ?: throw IllegalArgumentException("StateInit is missing code cell")
            val data = slice.loadMaybeRef()
                ?: throw IllegalArgumentException("StateInit is missing data cell")
            return code to data
        }

        private fun parseWalletData(version: WalletVersion, data: Cell): Pair<ByteArray, Long?> {
            val slice = data.beginParse()
            return when (version) {
                WalletVersion.V2R1,
                WalletVersion.V2R2 -> {
                    slice.loadUint(32) // seqno
                    val pubKey = slice.loadBytes(PUBLIC_KEY_SIZE)
                    pubKey to null
                }
                WalletVersion.V3R1,
                WalletVersion.V3R2,
                WalletVersion.V4R1,
                WalletVersion.V4R2 -> {
                    slice.loadUint(32) // seqno
                    val subwalletId = slice.loadUint(32)
                    val pubKey = slice.loadBytes(PUBLIC_KEY_SIZE)
                    pubKey to subwalletId
                }
                WalletVersion.V5R1 -> {
                    slice.loadBit() // is_signature_allowed
                    slice.loadUint(32) // seqno
                    val walletId = slice.loadUint(32)
                    val pubKey = slice.loadBytes(PUBLIC_KEY_SIZE)
                    pubKey to walletId
                }
            }
        }
    }
}
