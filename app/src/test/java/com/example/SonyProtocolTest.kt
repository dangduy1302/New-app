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
    fun `parseBattery extracts single headphone battery without touching earbuds`() {
        val initial = BatteryState()
        val singlePayload = byteArrayOf(0x11, 0x00, 78, 1)
        val updated = SonyProtocol.parseBattery(singlePayload, initial)
        assertNotNull(updated)
        assertEquals(78, updated!!.single)
        assertTrue(updated.singleCharging)
        assertEquals(78, updated.primarySingleLevel)
        assertEquals(-1, updated.left)
        assertEquals(-1, updated.right)
        assertEquals(-1, updated.case)
    }

    @Test
    fun `parseBattery extracts dual earbuds and charging case levels`() {
        val initial = BatteryState()
        val dualPayload = byteArrayOf(0x11, 0x09, 85, 0, 90, 1)
        val afterDual = SonyProtocol.parseBattery(dualPayload, initial)
        assertNotNull(afterDual)
        assertEquals(85, afterDual!!.left)
        assertFalse(afterDual.leftCharging)
        assertEquals(90, afterDual.right)
        assertTrue(afterDual.rightCharging)
        assertEquals(-1, afterDual.case)

        val casePayload = byteArrayOf(0x25, 0x0A, 64, 1)
        val afterCase = SonyProtocol.parseBattery(casePayload, afterDual)
        assertNotNull(afterCase)
        assertEquals(85, afterCase!!.left)
        assertEquals(90, afterCase.right)
        assertEquals(64, afterCase.case)
        assertTrue(afterCase.caseCharging)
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

        // Future Sony model matched via generic regex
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
