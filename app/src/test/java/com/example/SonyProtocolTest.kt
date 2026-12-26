package com.example

import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyFormFactor
import com.example.bluetooth.SonyProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class SonyProtocolTest {

    @Test
    fun `build and readFrame round-trips escaped bytes correctly`() {
        val payload = byteArrayOf(0x11, 0x09, 0x3E, 0x3C, 0x3D, 0x55)
        val frameBytes = SonyProtocol.build(SonyProtocol.TYPE_CMD2, 1, payload)

        val parsed = SonyProtocol.readFrame(ByteArrayInputStream(frameBytes))
        assertNotNull(parsed)
        assertEquals(SonyProtocol.TYPE_CMD2, parsed!!.type)
        assertEquals(1, parsed.seq)
        assertArrayEquals(payload, parsed.payload)
    }

    @Test
    fun `readFrame skips corrupted checksum frame and parses next valid frame`() {
        val valid = SonyProtocol.build(SonyProtocol.TYPE_CMD1, 0, byteArrayOf(0x11, 0x01, 80, 0, 0, 0))
        val corrupted = valid.copyOf().also { it[it.size - 2] = (it[it.size - 2].toInt() xor 0xFF).toByte() }
        val combined = corrupted + valid

        val parsed = SonyProtocol.readFrame(ByteArrayInputStream(combined))
        assertNotNull(parsed)
        assertEquals(SonyProtocol.TYPE_CMD1, parsed!!.type)
        assertEquals(80, parsed.payload[2].toInt() and 0xFF)
    }

    @Test
    fun `parseBattery extracts single headphone battery for V1 and V2`() {
        val v1 = SonyProtocol.parseBattery(byteArrayOf(0x11, 0x00, 78, 1), BatteryState())
        assertNotNull(v1)
        assertEquals(78, v1!!.single)
        assertTrue(v1.singleCharging)
        assertEquals(78, v1.primarySingleLevel)
        assertEquals(-1, v1.left)
        assertEquals(-1, v1.right)
        assertEquals(-1, v1.case)

        val v2 = SonyProtocol.parseBattery(byteArrayOf(0x23, 0x08, 62, 0), BatteryState())
        assertNotNull(v2)
        assertEquals(62, v2!!.single)
        assertFalse(v2.singleCharging)
    }

    @Test
    fun `parseBattery extracts dual earbuds and charging case for both V1 and V2`() {
        val v1Dual = SonyProtocol.parseBattery(byteArrayOf(0x11, 0x01, 77, 0, 82, 1), BatteryState())
        assertNotNull(v1Dual)
        assertEquals(77, v1Dual!!.left)
        assertFalse(v1Dual.leftCharging)
        assertEquals(82, v1Dual.right)
        assertTrue(v1Dual.rightCharging)
        assertTrue(v1Dual.dualStatusReceived)

        val v1Case = SonyProtocol.parseBattery(byteArrayOf(0x13, 0x02, 55, 0), v1Dual)
        assertNotNull(v1Case)
        assertEquals(55, v1Case!!.case)
        assertFalse(v1Case.caseCharging)
        assertTrue(v1Case.caseStatusReceived)

        val v2Dual = SonyProtocol.parseBattery(byteArrayOf(0x11, 0x09, 85, 0, 90, 1), BatteryState())
        assertNotNull(v2Dual)
        assertEquals(85, v2Dual!!.left)
        assertEquals(90, v2Dual.right)

        val v2Case = SonyProtocol.parseBattery(byteArrayOf(0x25, 0x0A, 64, 1), v2Dual)
        assertNotNull(v2Case)
        assertEquals(64, v2Case!!.case)
        assertTrue(v2Case.caseCharging)
    }

    @Test
    fun `parseBattery hides disconnected single earbud reported as 0 percent non-charging`() {
        val onlyLeft = SonyProtocol.parseBattery(byteArrayOf(0x11, 0x09, 84, 0, 0, 0), BatteryState())
        assertNotNull(onlyLeft)
        assertEquals(84, onlyLeft!!.left)
        assertEquals(-1, onlyLeft.right)
        assertTrue(onlyLeft.showLeftSlot)
        assertFalse(onlyLeft.showRightSlot)
        assertFalse(onlyLeft.showCaseSlot)
        assertEquals(4, onlyLeft.slotMask)

        // Charging at 0% must remain visible so user sees empty bud charging in case
        val zeroCharging = SonyProtocol.parseBattery(byteArrayOf(0x11, 0x09, 0, 1, 88, 0), BatteryState())
        assertNotNull(zeroCharging)
        assertEquals(0, zeroCharging!!.left)
        assertTrue(zeroCharging.leftCharging)
        assertTrue(zeroCharging.showLeftSlot)
        assertEquals(88, zeroCharging.right)
    }

    @Test
    fun `empty BatteryState and OS fallback do not pretend two earbuds are connected`() {
        val empty = BatteryState()
        assertFalse(empty.showLeftSlot)
        assertFalse(empty.showCaseSlot)
        assertFalse(empty.showRightSlot)
        assertEquals(0, empty.slotMask)

        val osFallback = BatteryState(single = 75)
        assertTrue(osFallback.isSingleFallbackOnly)
        assertEquals(8, osFallback.slotMask)
        assertFalse(osFallback.showLeftSlot)
        assertFalse(osFallback.showRightSlot)
    }

    @Test
    fun `parseBattery clamps unavailable 0xFF values to -1`() {
        val initial = BatteryState(left = 80, right = 80, case = 50)
        val payload = byteArrayOf(0x13, 0x09, 0xFF.toByte(), 0x01, 75, 0x00)
        val updated = SonyProtocol.parseBattery(payload, initial)
        assertNotNull(updated)
        assertEquals(-1, updated!!.left)
        assertFalse(updated.leftCharging)
        assertEquals(75, updated.right)
    }

    @Test
    fun `parseBattery ignores non-battery frames`() {
        val nonBattery = byteArrayOf(0x40, 0x09, 50, 0, 50, 0)
        assertNull(SonyProtocol.parseBattery(nonBattery, BatteryState()))
    }

    @Test
    fun `batteryCommandSpecs prioritizes cached scheme and deduplicates commands`() {
        val specs = SonyProtocol.batteryCommandSpecs(preferSingle = false, preferredScheme = "V1_CMD1_10")
        assertEquals(SonyProtocol.TYPE_CMD1, specs[0].type)
        assertEquals(0x10, specs[0].payload[0].toInt() and 0xFF)
        assertEquals(0x01, specs[0].payload[1].toInt() and 0xFF)
        assertEquals(specs.size, specs.toSet().size)

        assertEquals("V2_CMD1_22", SonyProtocol.inferBatteryScheme(SonyProtocol.TYPE_CMD1, byteArrayOf(0x23, 0x09, 80, 0, 80, 0)))
        assertEquals("V2_CMD2_10", SonyProtocol.inferBatteryScheme(SonyProtocol.TYPE_CMD2, byteArrayOf(0x11, 0x0A, 60, 0)))
        assertEquals("V1_CMD1_10", SonyProtocol.inferBatteryScheme(SonyProtocol.TYPE_CMD1, byteArrayOf(0x11, 0x01, 75, 0, 75, 0)))
    }

    @Test
    fun `parseModelName extracts printable ASCII model string`() {
        val modelBytes = "WH-1000XM5".toByteArray(Charsets.UTF_8)
        val payload = byteArrayOf(0x05, 0x01, modelBytes.size.toByte()) + modelBytes
        assertEquals("WH-1000XM5", SonyProtocol.parseModelName(payload))
    }

    @Test
    fun `hasSonyServiceUuid detects Sony UUIDs case-insensitively`() {
        assertTrue(SonyProtocol.hasSonyServiceUuid(listOf("96cc203e-5068-46ad-b32d-e316f5e069ba")))
        assertTrue(SonyProtocol.hasSonyServiceUuid(listOf("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")))
        assertFalse(SonyProtocol.hasSonyServiceUuid(listOf("0000110b-0000-1000-8000-00805f9b34fb")))
    }

    @Test
    fun `SonyDeviceCatalog identifies all Sony headphone families accurately`() {
        val wf4 = SonyDeviceCatalog.identify("LE_WF-1000XM4")
        assertEquals("Sony WF-1000XM4", wf4?.displayName)
        assertEquals(SonyFormFactor.TRUE_WIRELESS, wf4?.formFactor)

        val wf5 = SonyDeviceCatalog.identify("WF-1000XM5")
        assertEquals("Sony WF-1000XM5", wf5?.displayName)
        assertEquals("WF", wf5?.seriesTag)

        val linkBudsS = SonyDeviceCatalog.identify("LinkBuds S")
        assertEquals("Sony LinkBuds S", linkBudsS?.displayName)
        assertEquals(SonyFormFactor.TRUE_WIRELESS, linkBudsS?.formFactor)

        val wh5 = SonyDeviceCatalog.identify("WH-1000XM5")
        assertEquals("Sony WH-1000XM5", wh5?.displayName)
        assertEquals(SonyFormFactor.OVER_EAR, wh5?.formFactor)

        val ult = SonyDeviceCatalog.identify("ULT WEAR")
        assertEquals("Sony ULT WEAR", ult?.displayName)
        assertEquals(SonyFormFactor.OVER_EAR, ult?.formFactor)

        val ch720 = SonyDeviceCatalog.identify("WH-CH720N")
        assertEquals("Sony WH-CH720N", ch720?.displayName)
        assertEquals(SonyFormFactor.OVER_EAR, ch720?.formFactor)

        val wi = SonyDeviceCatalog.identify("WI-1000XM2")
        assertEquals("Sony WI-1000XM2", wi?.displayName)
        assertEquals(SonyFormFactor.NECKBAND, wi?.formFactor)

        val futureWf = SonyDeviceCatalog.identify("WF-C900N")
        assertEquals("Sony WF-C900N", futureWf?.displayName)
        assertEquals(SonyFormFactor.TRUE_WIRELESS, futureWf?.formFactor)
    }

    @Test
    fun `SonyDeviceCatalog uses firmware model name for renamed Sony headphones`() {
        val renamed = SonyDeviceCatalog.identify(
            rawName = "Tai nghe của Duy",
            hasSonyUuid = true,
            firmwareModelName = "WH-1000XM4",
        )
        assertNotNull(renamed)
        assertEquals("Sony WH-1000XM4", renamed!!.displayName)
        assertEquals(SonyFormFactor.OVER_EAR, renamed.formFactor)
    }

    @Test
    fun `SonyDeviceCatalog rejects non-Sony headphones and Sony speakers`() {
        assertNull(SonyDeviceCatalog.identify("AirPods Pro"))
        assertNull(SonyDeviceCatalog.identify("Galaxy Buds2 Pro"))
        assertNull(SonyDeviceCatalog.identify("OPPO Enco Air3"))
        assertNull(SonyDeviceCatalog.identify("JBL Tune 230NC"))
        assertNull(SonyDeviceCatalog.identify("SRS-XB33"))
        assertNull(SonyDeviceCatalog.identify("ULT FIELD 1"))
        assertNull(SonyDeviceCatalog.identify("Sony HT-A7000"))
    }
}
