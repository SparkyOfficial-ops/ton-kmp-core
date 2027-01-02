package ton.core

import ton.core.util.Hex
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalletStateInitTest {

    // Official Wallet v4r2 code BoC.
    private val v4r2CodeBoc =
        "te6ccgECFAEAAtQAART/APSkE/S88sgLAQIBIAIDAgFIBAUE+PKDCNcYINMf0x/THwL4I7vyZO1E0NMf0x/T//QE0VFDuvKhUVG68qIF+QFUEGT5EPKj+AAkpMjLH1JAyx9SMMv/UhD0AMntVPgPAdMHIcAAn2xRkyDXSpbTB9QC+wDoMOAhwAHjACHAAuMAAcADkTDjDQOkyMsfEssfy/8QERITAubQAdDTAyFxsJJfBOAi10nBIJJfBOAC0x8hghBwbHVnvSKCEGRzdHK9sJJfBeAD+kAwIPpEAcjKB8v/ydDtRNCBAUDXIfQEMFyBAQj0Cm+hMbOSXwfgBdM/yCWCEHBsdWe6kjgw4w0DghBkc3RyupJfBuMNBgcCASAICQB4AfoA9AQw+CdvIjBQCqEhvvLgUIIQcGx1Z4MesXCAGFAEywUmzxZY+gIZ9ADLaRfLH1Jgyz8gyYBA+wAGAIpQBIEBCPRZMO1E0IEBQNcgyAHPFvQAye1UAXKwjiOCEGRzdHKDHrFwgBhQBcsFUAPPFiP6AhPLassfyz/JgED7AJJfA+ICASAKCwBZvSQrb2omhAgKBrkPoCGEcNQICEekk30pkQzmkD6f+YN4EoAbeBAUiYcVnzGEAgFYDA0AEbjJftRNDXCx+AA9sp37UTQgQFA1yH0BDACyMoHy//J0AGBAQj0Cm+hMYAIBIA4PABmtznaiaEAga5Drhf/AABmvHfaiaEAQa5DrhY/AAG7SB/oA1NQi+QAFyMoHFcv/ydB3dIAYyMsFywIizxZQBfoCFMtrEszMyXP7AMhAFIEBCPRR8qcCAHCBAQjXGPoA0z/IVCBHgQEI9FHyp4IQbm90ZXB0gBjIywXLAlAGzxZQBPoCFMtqEssfyz/Jc/sAAgBsgQEI1xj6ANM/MFIkgQEI9Fnyp4IQZHN0cnB0gBjIywXLAlAFzxZQA/oCE8tqyx8Syz/Jc/sAAAr0AMntVA=="

    // Live testnet Wallet v4r2 data BoC captured from 0QCqFrX1DL5i1EVSvFaINW8ky9znid3UeTiuZADs4p1gKp-l.
    private val testnetV4r2DataBoc =
        "te6ccgEBAQEAKwAAUQAAAAMpqaMXgYrjVu29QxvdcbHhcxUDZA9JaPreHZF31GvE6QphlUpA"

    @Test
    fun parsesLiveTestnetV4r2CodeAndDataCells() {
        val code = Boc.fromBase64(v4r2CodeBoc)
        val data = Boc.fromBase64(testnetV4r2DataBoc)

        assertEquals(WalletVersion.V4R2, WalletVersion.fromCodeHash(code.hash()))

        val extracted = WalletStateInit.extractPublicKey(code, data)
        assertNotNull(extracted)
        assertEquals(32, extracted.size)

        val stateInitCell = Cell.build {
            storeBit(false) // split_depth = none
            storeBit(false) // special = none
            storeBit(true)  // code present
            storeRef(code)
            storeBit(true)  // data present
            storeRef(data)
            storeBit(false) // library = empty
        }
        val parsed = WalletStateInit.fromBase64(stateInitCell.toBocBase64())
        assertEquals(WalletVersion.V4R2, parsed.version)
        assertEquals(698_983_191L, parsed.subwalletId)
        assertContentEquals(extracted, parsed.publicKey)
        assertTrue(parsed.matchesPublicKey(extracted))
        assertTrue(parsed.matchesAddress(parsed.deriveAddress(workchain = 0)))
        assertFalse(parsed.matchesAddress(Address(0, ByteArray(32) { 0x11 })))
    }

    @Test
    fun walletVersionLookupMatchesAllStandardCodeHashes() {
        for (version in WalletVersion.entries) {
            val hashBytes = Hex.decode(version.codeHashHex)
            assertEquals(32, hashBytes.size)
            assertEquals(version, WalletVersion.fromCodeHash(hashBytes))
            assertEquals(version, WalletVersion.fromCodeHashHex(version.codeHashHex.uppercase()))
        }
        assertNull(WalletVersion.fromCodeHash(ByteArray(31)))
        assertNull(WalletVersion.fromCodeHash(ByteArray(32)))
        assertNull(WalletVersion.fromCodeHashHex("deadbeef"))
    }

    @Test
    fun rejectsUnknownCodeHashAndMalformedStateInit() {
        val unknownCode = Cell.build { storeUint(0x1234L, 16) }
        val data = Cell.build { storeBytes(ByteArray(40)) }
        val unknownStateInit = Cell.build {
            storeBit(false)
            storeBit(false)
            storeBit(true)
            storeRef(unknownCode)
            storeBit(true)
            storeRef(data)
            storeBit(false)
        }

        assertNull(WalletStateInit.parseOrNull(unknownStateInit))
        assertNull(WalletStateInit.extractPublicKey(unknownCode, data))
        assertFailsWith<IllegalArgumentException> {
            WalletStateInit.parse(unknownStateInit)
        }

        val missingData = Cell.build {
            storeBit(false)
            storeBit(false)
            storeBit(true)
            storeRef(Boc.fromBase64(v4r2CodeBoc))
            storeBit(false)
            storeBit(false)
        }
        assertNull(WalletStateInit.parseOrNull(missingData))
        assertNull(WalletStateInit.fromBase64OrNull("not-valid-boc"))
    }

    @Test
    fun handlesStateInitWithSplitDepthAndSpecialPrefix() {
        val code = Boc.fromBase64(v4r2CodeBoc)
        val pubKey = ByteArray(32) { (it + 1).toByte() }
        val data = Cell.build {
            storeUint(0L, 32)
            storeUint(698_983_191L, 32)
            storeBytes(pubKey)
            storeBit(false)
        }
        val stateInit = Cell.build {
            storeBit(true)      // split_depth present
            storeUint(5L, 5)
            storeBit(true)      // special present
            storeBit(true)      // tick
            storeBit(false)     // tock
            storeBit(true)      // code
            storeRef(code)
            storeBit(true)      // data
            storeRef(data)
            storeBit(false)     // library
        }

        val parsed = WalletStateInit.parse(stateInit)
        assertEquals(WalletVersion.V4R2, parsed.version)
        assertContentEquals(pubKey, parsed.publicKey)
        assertTrue(parsed.matchesPublicKey(pubKey))
        assertFalse(parsed.matchesPublicKey(ByteArray(32)))
    }

    @Test
    fun extractsPublicKeyAcrossAllWalletDataLayoutsFromV2r1ToV5r1() {
        val pubKey = ByteArray(32) { (0xA0 + it).toByte() }

        val v2Data = Cell.build {
            storeUint(7L, 32) // seqno
            storeBytes(pubKey)
        }
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V2R1, v2Data))
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V2R2, v2Data))

        val v3AndV4Data = Cell.build {
            storeUint(12L, 32) // seqno
            storeUint(698_983_191L, 32) // subwallet_id
            storeBytes(pubKey)
            storeBit(false) // plugins dict (v4)
        }
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V3R1, v3AndV4Data))
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V3R2, v3AndV4Data))
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V4R1, v3AndV4Data))
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V4R2, v3AndV4Data))

        val v5Data = Cell.build {
            storeBit(true) // is_signature_allowed
            storeUint(0L, 32) // seqno
            storeUint(2_147_483_409L, 32) // wallet_id
            storeBytes(pubKey)
            storeBit(false) // extensions dict
        }
        assertContentEquals(pubKey, WalletStateInit.extractPublicKey(WalletVersion.V5R1, v5Data))

        // Truncated data cell returns null instead of throwing.
        val truncated = Cell.build { storeUint(0L, 32) }
        assertNull(WalletStateInit.extractPublicKey(WalletVersion.V5R1, truncated))
    }
}
