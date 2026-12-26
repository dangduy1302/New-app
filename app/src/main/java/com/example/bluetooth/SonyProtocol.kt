package com.example.bluetooth

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Mức pin tai nghe và hộp sạc. -1 nghĩa là chưa có dữ liệu hoặc thiết bị đang tắt/ngoài tầm.
 * - single: Pin duy nhất cho tai nghe chụp tai (WH-*, ULT WEAR, MDR-*) hoặc vòng cổ (WI-*).
 * - left / right / case: Pin cho tai nghe True Wireless (WF-*, LinkBuds, INZONE Buds).
 */
data class BatteryState(
    val left: Int = -1,
    val leftCharging: Boolean = false,
    val right: Int = -1,
    val rightCharging: Boolean = false,
    val case: Int = -1,
    val caseCharging: Boolean = false,
    val single: Int = -1,
    val singleCharging: Boolean = false,
    val updatedAtMillis: Long = 0L,
) {
    val hasAnyData: Boolean
        get() = left in 0..100 || right in 0..100 || case in 0..100 || single in 0..100

    /** Trả về mức pin tổng hợp tốt nhất cho tai nghe chụp tai / vòng cổ (ưu tiên single, fallback left/right). */
    val primarySingleLevel: Int
        get() = when {
            single in 0..100 -> single
            left in 0..100 -> left
            right in 0..100 -> right
            else -> -1
        }

    val primarySingleCharging: Boolean
        get() = when {
            single in 0..100 -> singleCharging
            left in 0..100 -> leftCharging
            right in 0..100 -> rightCharging
            else -> false
        }

    /** Hiển thị tai trái khi chưa có dữ liệu ban đầu hoặc khi tai trái đang hoạt động (0..100). */
    val showLeftSlot: Boolean
        get() = if (!hasAnyData) true else left in 0..100

    /** Hiển thị hộp sạc khi chưa có dữ liệu ban đầu hoặc khi hộp sạc có báo pin (0..100). */
    val showCaseSlot: Boolean
        get() = if (!hasAnyData) true else case in 0..100

    /** Hiển thị tai phải khi chưa có dữ liệu ban đầu hoặc khi tai phải đang hoạt động (0..100). */
    val showRightSlot: Boolean
        get() = if (!hasAnyData) true else right in 0..100

    /** Chữ ký hiển thị dùng để phát hiện khi nào cần dựng lại hàng tai nghe/hộp sạc. */
    val slotMask: Int
        get() = (if (showLeftSlot) 4 else 0) or
            (if (showCaseSlot) 2 else 0) or
            (if (showRightSlot) 1 else 0)
}

/**
 * Giao thức Sony Headphones Connect / Sound Connect qua Bluetooth Classic (RFCOMM).
 * Khung: 0x3E | type | seq | len(4 byte big-endian) | payload | checksum | 0x3C
 */
object SonyProtocol {
    val SONY_UUID: UUID = UUID.fromString("96CC203E-5068-46ad-B32D-E316F5E069BA")
    val SONY_UUID_V2: UUID = UUID.fromString("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")
    val SONY_UUID_ALT: UUID = UUID.fromString("931C7E8A-540F-4686-B798-E8DF0A2AD9F7")

    val ALL_SONY_UUIDS: List<UUID> = listOf(SONY_UUID, SONY_UUID_V2, SONY_UUID_ALT)

    const val TYPE_ACK = 0x01
    const val TYPE_CMD1 = 0x0C
    const val TYPE_CMD2 = 0x0E

    private const val START = 0x3E
    private const val END = 0x3C
    private const val ESC = 0x3D

    private const val BAT_SINGLE = 0x00 // Tai nghe chụp tai / vòng cổ (WH, WI, MDR, ULT)
    private const val BAT_DUAL = 0x09   // Tai trái + tai phải (WF, LinkBuds)
    private const val BAT_CASE = 0x0A   // Hộp sạc (WF, LinkBuds)

    private const val CMD_DEVICE_INFO_GET = 0x04
    private const val CMD_DEVICE_INFO_RET = 0x05
    private const val INFO_TYPE_MODEL_NAME = 0x01

    fun build(type: Int, seq: Int, payload: ByteArray): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write(type)
            write(seq)
            write(ByteBuffer.allocate(4).putInt(payload.size).array())
            write(payload)
        }.toByteArray()
        val sum = (body.sumOf { it.toInt() and 0xFF } and 0xFF).toByte()
        val out = ByteArrayOutputStream()
        out.write(START)
        for (b in body + sum) {
            val v = b.toInt() and 0xFF
            if (v == START || v == END || v == ESC) {
                out.write(ESC)
                out.write(v and 0xEF)
            } else {
                out.write(v)
            }
        }
        out.write(END)
        return out.toByteArray()
    }

    fun init(): ByteArray = build(TYPE_CMD1, 0, byteArrayOf(0x00, 0x00))

    fun ack(receivedSeq: Int): ByteArray =
        build(TYPE_ACK, if (receivedSeq == 0) 1 else 0, ByteArray(0))

    /** Yêu cầu firmware trả về tên model chính xác của tai nghe Sony (phòng trường hợp user đổi tên Bluetooth). */
    fun deviceInfoModelRequest(seq: Int = 1): ByteArray =
        build(TYPE_CMD1, seq and 1, byteArrayOf(CMD_DEVICE_INFO_GET.toByte(), INFO_TYPE_MODEL_NAME.toByte()))

    /** Yêu cầu pin theo cả 2 đời giao thức Sony (V1: 0x22, V2: 0x10), ưu tiên đúng loại tai nghe để phản hồi nhanh nhất. */
    fun batteryRequests(startSeq: Int, preferSingle: Boolean = false): List<ByteArray> {
        var s = startSeq
        val list = mutableListOf<ByteArray>()
        val order = if (preferSingle) {
            intArrayOf(BAT_SINGLE, BAT_DUAL, BAT_CASE)
        } else {
            intArrayOf(BAT_DUAL, BAT_CASE, BAT_SINGLE)
        }
        for (t in order) {
            list += build(TYPE_CMD2, s++ and 1, byteArrayOf(0x10, t.toByte()))
            list += build(TYPE_CMD1, s++ and 1, byteArrayOf(0x22, t.toByte()))
        }
        return list
    }

    /** Kiểm tra danh sách ParcelUuid của BluetoothDevice có chứa UUID đặc trưng của Sony hay không. */
    fun hasSonyServiceUuid(uuidStrings: Collection<String>): Boolean {
        val sonySet = ALL_SONY_UUIDS.map { it.toString().lowercase() }.toSet()
        return uuidStrings.any { it.lowercase() in sonySet }
    }

    /**
     * Sắp xếp thứ tự UUID cần kết nối: ưu tiên UUID đã từng kết nối thành công,
     * tiếp theo là UUID có trong device.uuids của tai nghe, sau đó mới đến các UUID còn lại.
     */
    fun prioritizeUuids(
        advertisedUuids: Collection<String>,
        cachedUuid: UUID? = null,
    ): List<UUID> {
        val advLower = advertisedUuids.map { it.lowercase() }.toSet()
        val ordered = LinkedHashSet<UUID>()
        if (cachedUuid != null && cachedUuid in ALL_SONY_UUIDS) {
            ordered.add(cachedUuid)
        }
        ALL_SONY_UUIDS.forEach { uuid ->
            if (uuid.toString().lowercase() in advLower) ordered.add(uuid)
        }
        ordered.addAll(ALL_SONY_UUIDS)
        return ordered.toList()
    }

    data class Frame(val type: Int, val seq: Int, val payload: ByteArray)

    /** Đọc 1 khung từ RFCOMM stream (blocking). Trả null nếu stream đóng. */
    fun readFrame(input: InputStream): Frame? {
        val buf = ByteArrayOutputStream()
        var started = false
        var escaped = false
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (!started) {
                if (b == START) started = true
                continue
            }
            if (b == END) break
            if (escaped) {
                buf.write(b or 0x10)
                escaped = false
            } else if (b == ESC) {
                escaped = true
            } else {
                buf.write(b)
            }
        }
        val d = buf.toByteArray()
        if (d.size < 7) return Frame(-1, 0, ByteArray(0))
        return Frame(
            type = d[0].toInt() and 0xFF,
            seq = d[1].toInt() and 0xFF,
            payload = d.copyOfRange(6, d.size - 1),
        )
    }

    /**
     * Trích xuất tên model từ gói phản hồi DEVICE_INFO_RET (0x05 | 0x01 | len | ASCII bytes).
     */
    fun parseModelName(payload: ByteArray): String? {
        if (payload.size < 4) return null
        val cmd = payload[0].toInt() and 0xFF
        val infoType = payload[1].toInt() and 0xFF
        if (cmd != CMD_DEVICE_INFO_RET || infoType != INFO_TYPE_MODEL_NAME) return null

        val len = payload[2].toInt() and 0xFF
        if (len <= 0 || 3 + len > payload.size) return null

        val raw = String(payload, 3, len, Charsets.UTF_8).trim()
        val isValidPrintable = raw.isNotEmpty() && raw.all { it.code in 0x20..0x7E }
        return raw.takeIf { isValidPrintable }
    }

    /**
     * Trả về BatteryState mới nếu payload chứa gói tin pin hợp lệ, ngược lại trả null.
     */
    fun parseBattery(payload: ByteArray, current: BatteryState): BatteryState? {
        if (payload.size < 4) return null
        val cmd = payload[0].toInt() and 0xFF
        if (cmd != 0x11 && cmd != 0x13 && cmd != 0x23 && cmd != 0x25) return null

        fun rawByte(i: Int) = payload[i].toInt() and 0xFF
        fun validLevel(raw: Int) = if (raw in 0..100) raw else -1

        return when (payload[1].toInt() and 0xFF) {
            BAT_SINGLE -> {
                val lvl = validLevel(rawByte(2))
                val chg = rawByte(3) != 0
                current.copy(
                    single = lvl,
                    singleCharging = chg && lvl >= 0,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            BAT_DUAL -> {
                if (payload.size < 6) return null
                val l = validLevel(rawByte(2))
                val lc = rawByte(3) != 0
                val r = validLevel(rawByte(4))
                val rc = rawByte(5) != 0
                current.copy(
                    left = l,
                    leftCharging = lc && l >= 0,
                    right = r,
                    rightCharging = rc && r >= 0,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            BAT_CASE -> {
                val c = validLevel(rawByte(2))
                val cc = rawByte(3) != 0
                current.copy(
                    case = c,
                    caseCharging = cc && c >= 0,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            else -> null
        }
    }
}
