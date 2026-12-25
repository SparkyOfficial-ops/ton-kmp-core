package ton.core

import ton.core.util.Base64Codec
import ton.core.util.Crc16
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TonCoreTest {

    private val sampleRaw = "0:83dfd552e63729b472fcbcc8c45ebcc6691702558b68ec7527e1ba403a0f31a8"
    private val sampleFriendlyBounceable = "EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N"

    @Test
    fun parseRawAndUserFriendlyAddressVariants() {
        val fromRaw = Address.parse(sampleRaw)
        val fromFriendly = Address.parse(sampleFriendlyBounceable)

        assertEquals(0, fromRaw.workchain)
        assertEquals(fromRaw, fromFriendly)
        assertTrue(fromFriendly.isBounceable)
        assertFalse(fromFriendly.isTestnetOnly)
        assertEquals(sampleFriendlyBounceable, fromRaw.toUserFriendly(bounceable = true))
        assertEquals(sampleRaw, fromFriendly.toRaw())

        val nonBounceable = fromRaw.toUserFriendly(bounceable = false, testnetOnly = false)
        assertTrue(nonBounceable.startsWith("UQ"))
        val parsedNonBounceable = Address.parse(nonBounceable)
        assertFalse(parsedNonBounceable.isBounceable)
        assertFalse(parsedNonBounceable.isTestnetOnly)

        val testnetBounceable = fromRaw.toUserFriendly(bounceable = true, testnetOnly = true)
        assertTrue(testnetBounceable.startsWith("kQ"))
        val parsedTestnetBounceable = Address.parse(testnetBounceable)
        assertTrue(parsedTestnetBounceable.isBounceable)
        assertTrue(parsedTestnetBounceable.isTestnetOnly)

        val testnetNonBounceable = fromRaw.toUserFriendly(bounceable = false, testnetOnly = true)
        assertTrue(testnetNonBounceable.startsWith("0Q"))
        val parsedTestnetNonBounceable = Address.parse(testnetNonBounceable)
        assertFalse(parsedTestnetNonBounceable.isBounceable)
        assertTrue(parsedTestnetNonBounceable.isTestnetOnly)
        assertEquals(fromRaw, parsedTestnetNonBounceable)
    }

    @Test
    fun masterchainAddressAndValidationHelpers() {
        val masterRaw = "-1:3333333333333333333333333333333333333333333333333333333333333333"
        val master = Address.parse(masterRaw)
        assertEquals(-1, master.workchain)
        assertEquals(masterRaw, master.toRaw())
        val friendly = master.toUserFriendly(bounceable = true)
        assertTrue(friendly.startsWith("Ef"))
        assertEquals(master, Address.parse(friendly))

        assertNotNull(Address.parseOrNull(sampleFriendlyBounceable))
        assertTrue(Address.isValid(sampleRaw))
        assertTrue(Address.isValid(masterRaw))

        assertNull(Address.parseOrNull(""))
        assertNull(Address.parseOrNull("not-an-address"))
        assertNull(Address.parseOrNull("0:1234"))
        assertFalse(Address.isValid(sampleFriendlyBounceable.dropLast(1) + "A"))
    }

    @Test
    fun rejectAddressWithCorruptedCrcOrUnknownTag() {
        val corrupted = sampleFriendlyBounceable.dropLast(1) + "A"
        assertFailsWith<IllegalArgumentException> {
            Address.parse(corrupted)
        }

        // Valid CRC16 with an invalid tag byte (0x22)
        val raw = ByteArray(36)
        raw[0] = 0x22
        raw[1] = 0x00
        val crc = Crc16.compute(raw, 0, 34)
        raw[34] = ((crc ushr 8) and 0xFF).toByte()
        raw[35] = (crc and 0xFF).toByte()
        val badTagFriendly = Base64Codec.encode(raw, urlSafe = true)

        assertFailsWith<IllegalArgumentException> {
            Address.parse(badTagFriendly)
        }
        assertFalse(Address.isValid(badTagFriendly))
    }

    @Test
    fun coinsArithmetic128BitAndOverflow() {
        val a = Coins.ofTon("1.25")
        val b = Coins.ofNano(500_000_000L)
        assertEquals("1.75", (a + b).toTonString())
        assertEquals("0.75", (a - b).toTonString())
        assertEquals("2.5", (a * 2L).toTonString())
        assertEquals("0.1", Coins.ofTon("0.1").toTonString())
        assertEquals(100_000_000L, Coins.ofTon("0.1").nanotons)

        // 18-decimal jetton amount exceeding Long.MAX_VALUE
        val largeJetton = Coins.ofNano("100000000000000000000000000")
        assertEquals("100000000000000000000000000", largeJetton.toRawString())
        assertEquals(largeJetton, Coins.ofBigEndianBytes(largeJetton.toBigEndianBytes()))
        assertFailsWith<ArithmeticException> {
            largeJetton.nanotons
        }

        assertFailsWith<ArithmeticException> {
            Coins.ofNano(10L) - Coins.ofNano(20L)
        }

        val max128 = Coins.ofBigEndianBytes(ByteArray(16) { 0xFF.toByte() })
        assertFailsWith<ArithmeticException> {
            max128 + Coins.ofNano(1L)
        }
        assertFailsWith<ArithmeticException> {
            max128 * 2L
        }
    }

    @Test
    fun bitStringValidationErrorMessageAndAugmentation() {
        val err = assertFailsWith<IllegalArgumentException> {
            BitString.of(byteArrayOf(0x01), bitLength = 16)
        }
        assertTrue(err.message!!.contains("(1)"), "Unexpected message: ${err.message}")

        val bits = BitString.fromBinary("10110")
        val augmented = bits.toAugmentedByteArray()
        assertEquals(bits, BitString.fromAugmentedBytes(augmented, hasCompletionTag = true))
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
    fun snakeStringEncodingHandlesShortBoundaryAndLongUtf8Comments() {
        val cases = listOf(
            "",
            "Hello TON",
            "a".repeat(123),
            "b".repeat(124),
            "Long TON payment memo ".repeat(20),
            "Multibyte UTF-8 text: \u00e9\u00fc\u041f\u0440\u0438\u0432\u0456\u0442 ".repeat(15)
        )

        for (comment in cases) {
            val cell = Cell.build {
                storeUint(0L, 32)
                storeSnakeString(comment)
            }
            val decoded = Boc.fromBase64(cell.toBocBase64())
            assertContentEquals(cell.hash(), decoded.hash())

            val slice = decoded.beginParse()
            assertEquals(0L, slice.loadUint(32))
            assertEquals(comment, slice.loadStringTail())
        }
    }

    @Test
    fun cellRejectsExoticTypeAndBounds() {
        val ex = assertFailsWith<UnsupportedOperationException> {
            Cell(bits = BitString.EMPTY, refs = emptyList(), type = CellType.PRUNED_BRANCH)
        }
        assertTrue(ex.message!!.contains("PRUNED_BRANCH"))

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
    fun bocRoundTripWithAndWithoutCrc32cAcrossBitLengths() {
        val bitLengths = listOf(0, 1, 5, 7, 8, 9, 127, 256, 511, 1022, 1023)
        for (len in bitLengths) {
            val cell = Cell.build {
                for (i in 0 until len) {
                    storeBit(i % 3 == 0)
                }
            }
            for (crc in listOf(false, true)) {
                val serialized = Boc.serialize(cell, hasCrc32c = crc)
                val restored = Boc.deserialize(serialized)
                assertContentEquals(cell.hash(), restored.hash())
                assertEquals(len, restored.bits.length)
                assertEquals(cell.bits, restored.bits)
            }
        }

        val withCrc = Boc.serialize(Cell.build { storeUint(0x12345678L, 32) }, hasCrc32c = true)
        withCrc[withCrc.lastIndex] = (withCrc[withCrc.lastIndex].toInt() xor 0x01).toByte()
        assertFailsWith<IllegalArgumentException> {
            Boc.deserialize(withCrc)
        }
    }

    @Test
    fun bocNestedTreeDeduplicationAndUnsupportedFeatures() {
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

        val hex = root.toBocHex(hasCrc32c = true)
        val restored = Boc.fromHex(hex)
        assertEquals(root, restored)
        assertContentEquals(root.hash(), restored.hash())
        assertEquals(2, restored.depth())
        assertFalse(restored.isExotic)

        val multiRootBytes = byteArrayOf(
            0xB5.toByte(), 0xEE.toByte(), 0x9C.toByte(), 0x72.toByte(),
            0x01, 0x01,
            0x02,
            0x02,
            0x00,
            0x04
        )
        assertFailsWith<UnsupportedOperationException> {
            Boc.deserialize(multiRootBytes)
        }
    }
}
