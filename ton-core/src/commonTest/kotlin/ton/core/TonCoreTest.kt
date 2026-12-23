package ton.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TonCoreTest {

    // Mainnet Elector / Foundation-style sample address
    private val sampleRaw = "0:83dfd552e63729b472fcbcc8c45ebcc6691702558b68ec7527e1ba403a0f31a8"
    private val sampleFriendlyBounceable = "EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N"

    @Test
    fun parseRawAndUserFriendlyAddress() {
        val fromRaw = Address.parse(sampleRaw)
        val fromFriendly = Address.parse(sampleFriendlyBounceable)

        assertEquals(0, fromRaw.workchain)
        assertEquals(fromRaw, fromFriendly)
        assertTrue(fromFriendly.isBounceable)
        assertEquals(sampleFriendlyBounceable, fromRaw.toUserFriendly(bounceable = true))
        assertTrue(fromRaw.toUserFriendly(bounceable = false).startsWith("UQ"))
        assertEquals(sampleRaw, fromFriendly.toRaw())
    }

    @Test
    fun rejectAddressWithCorruptedCrc() {
        val corrupted = sampleFriendlyBounceable.dropLast(1) + "A"
        assertFailsWith<IllegalArgumentException> {
            Address.parse(corrupted)
        }
    }

    @Test
    fun coinsArithmeticAndFormatting() {
        val a = Coins.ofTon("1.25")
        val b = Coins.ofNano(500_000_000L)
        assertEquals("1.75", (a + b).toTonString())
        assertEquals("0.75", (a - b).toTonString())
        assertEquals("2.5", (a * 2L).toTonString())

        assertFailsWith<ArithmeticException> {
            Coins.ofNano(10L) - Coins.ofNano(20L)
        }
    }

    @Test
    fun cellBuilderAndSliceRoundTrip() {
        val dest = Address.parse(sampleRaw)
        val child = Cell.build {
            storeUint(0xDEADBEEFL, 32)
        }
        val cell = Cell.build {
            storeBit(true)
            storeInt(-42L, 8)
            storeAddress(dest)
            storeCoins(Coins.ofTon("3.5"))
            storeRef(child)
        }

        val slice = cell.beginParse()
        assertTrue(slice.loadBit())
        assertEquals(-42L, slice.loadInt(8))
        assertEquals(dest, slice.loadAddress())
        assertEquals(Coins.ofTon("3.5"), slice.loadCoins())
        val loadedChild = slice.loadRef()
        assertEquals(0xDEADBEEFL, loadedChild.beginParse().loadUint(32))
        slice.endParse()
    }

    @Test
    fun cellRejectsExoticType() {
        val ex = assertFailsWith<UnsupportedOperationException> {
            Cell(bits = BitString.EMPTY, refs = emptyList(), type = CellType.PRUNED_BRANCH)
        }
        assertEquals("Too exotic for me", ex.message)
    }

    @Test
    fun cellRejectsBitAndRefLimits() {
        assertFailsWith<IllegalArgumentException> {
            val builder = CellBuilder()
            repeat(1024) { builder.storeBit(true) }
        }
        assertFailsWith<IllegalArgumentException> {
            val builder = CellBuilder()
            repeat(5) { builder.storeRef(Cell.EMPTY) }
        }
    }

    @Test
    fun bocMainnetCommentCellRoundTrip() {
        // Real mainnet-style text comment cell: op=0x00000000 + "Hello TON"
        val commentCell = Cell.build {
            storeUint(0L, 32)
            storeStringTail("Hello TON")
        }

        val bocBase64 = commentCell.toBocBase64()
        val decoded = Boc.fromBase64(bocBase64)

        assertEquals(commentCell, decoded)
        val slice = decoded.beginParse()
        assertEquals(0L, slice.loadUint(32))
        assertEquals("Hello TON", slice.loadStringTail())
        slice.endParse()
    }

    @Test
    fun bocNestedMainnetTreeAndMultiRootFails() {
        // 3-cell tree (shared leaf ref tests topological deduplication)
        val leaf = Cell.build { storeUint(0x1337L, 16) }
        val mid = Cell.build {
            storeUint(1L, 8)
            storeRef(leaf)
        }
        val root = Cell.build {
            storeUint(0xCAFEBABEL, 32)
            storeRef(mid)
            storeRef(leaf)
        }

        val hex = root.toBocHex()
        val restored = Boc.fromHex(hex)
        assertEquals(root, restored)
        assertEquals(2, restored.depth())

        // Craft a minimal BoC header claiming roots=2 -> must throw NotImplementedError("someday")
        val multiRootBytes = byteArrayOf(
            0xB5.toByte(), 0xEE.toByte(), 0x9C.toByte(), 0x72.toByte(),
            0x01, 0x01, // size_bytes=1, off_bytes=1
            0x02,       // cells=2
            0x02,       // roots=2
            0x00,       // absent=0
            0x04        // tot_cells_size=4
        )
        val err = assertFailsWith<NotImplementedError> {
            Boc.deserialize(multiRootBytes)
        }
        assertEquals("someday", err.message)
        assertFalse(restored.isExotic)
    }
}
