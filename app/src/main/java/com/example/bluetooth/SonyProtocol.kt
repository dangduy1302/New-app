package com.example.bluetooth

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Mức pin tai nghe và hộp sạc. -1 nghĩa là chưa có dữ liệu hoặc thiết bị đang tắt/ngoài tầm.
 * - single: Pin duy nhất cho tai nghe chụp tai (WH-*, ULT WEAR, MDR-*), vòng cổ (WI-*),
 *   hoặc fallback OS khi không mở được kênh RFCOMM Sony.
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
    val dualStatusReceived: Boolean = false,
    val caseStatusReceived: Boolean = false,
    val updatedAtMillis: Long = 0L,
) {
    val hasAnyData: Boolean
        get() = left in 0..100 || right in 0..100 || case in 0..100 || single in 0..100

    val hasAnyEarbudOrCase: Boolean
        get() = left in 0..100 || right in 0..100 || case in 0..100

    /** True khi chỉ có pin đơn fallback từ OS cho tai nghe True Wireless (tránh bịa 2 tai nghe). */
    val isSingleFallbackOnly: Boolean
        get() = !hasAnyEarbudOrCase && single in 0..100

    /** Trả về mức pin tổng hợp tốt nhất cho tai nghe chụp tai / vòng cổ. */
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

    /** Chỉ hiển thị tai trái khi thực sự có dữ liệu pin hợp lệ (0..100). */
    val showLeftSlot: Boolean
        get() = left in 0..100

    /** Chỉ hiển thị hộp sạc khi thực sự có dữ liệu pin hợp lệ (0..100). */
    val showCaseSlot: Boolean
        get() = case in 0..100

    /** Chỉ hiển thị tai phải khi thực sự có dữ liệu pin hợp lệ (0..100). */
    val showRightSlot: Boolean
        get() = right in 0..100

    /** Chữ ký hiển thị dùng để phát hiện khi nào cần dựng lại hàng tai nghe/hộp sạc. */
    val slotMask: Int
        get() = when {
            !hasAnyEarbudOrCase && single in 0..100 -> 8 // single OS fallback
            !hasAnyEarbudOrCase -> 0 // đang đọc pin (chưa hiện giả 2 tai!)
            else -> (if (showLeftSlot) 4 else 0) or
                (if (showCaseSlot) 2 else 0) or
                (if (showRightSlot) 1 else 0)
        }
}

/**
 * Giao thức Sony Headphones Connect / Sound Connect qua Bluetooth Classic (RFCOMM).
 * Khung: 0x3E | type | seq | len(4 byte big-endian) | payload | checksum | 0x3C
 *
 * Hỗ trợ đầy đủ cả 2 đời giao thức:
 * - V1 (WH-1000XM3, WF-1000XM3, WI-1000XM2...): type 0x0C, cmd 0x10/0x11/0x13, inquired 0x00 (single), 0x01 (dual), 0x02 (case)
 * - V2 (WF-1000XM4/XM5, LinkBuds, WH-1000XM4/XM5/XM6...): type 0x0C/0x0E, cmd 0x10/0x11/0x13 & 0x22/0x23/0x25, inquired 0x00/0x08 (single), 0x01/0x09 (dual), 0x02/0x0A (case)
 */
object SonyProtocol {
    val SONY_UUID: UUID = UUID.fromString("96CC203E-5068-46ad-B32D-E316F5E069BA")
    val SONY_UUID_V2: UUID = UUID.fromString("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")
    val SONY_UUID_ALT: UUID = UUID.fromString("931C7E8A-540F-4686-B798-E8DF0A2AD9F7")

    val ALL_SONY_UUIDS: List<UUID> = listOf(SONY_UUID, SONY_UUID_V2, SONY_UUID_ALT)

    const val TYPE_ACK = 0x01
    const val TYPE_CMD1 = 0x0C // DATA_MDR (Table 1)
    const val TYPE_CMD2 = 0x0E // DATA_MDR_NO2 (Table 2)

    private const val START = 0x3E
    private const val END = 0x3C
    private const val ESC = 0x3D

    // Battery inquired types across V1 & V2 firmware
    private const val BAT_SINGLE_V1 = 0x00
    private const val BAT_DUAL_V1 = 0x01
    private const val BAT_CASE_V1 = 0x02

    private const val BAT_SINGLE_V2 = 0x08
    private const val BAT_DUAL_V2 = 0x09
    private const val BAT_CASE_V2 = 0x0A

    // Charging status values from Sony firmware
    private const val STATUS_NOT_CHARGING = 0x00
    private const val STATUS_CHARGING = 0x01

    private const val CMD_DEVICE_INFO_GET = 0x04
    private const val CMD_DEVICE_INFO_RET = 0x05
    private const val INFO_TYPE_MODEL_NAME = 0x01

    /** Một lệnh chờ gửi để dịch vụ gán đúng seq luân phiên (0 -> 1 -> 0) theo chuẩn Stop-and-Wait ARQ của Sony. */
    data class RawCommand(val type: Int, val payload: ByteArray) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is RawCommand) return false
            return type == other.type && payload.contentEquals(other.payload)
        }

        override fun hashCode(): Int {
            return 31 * type + payload.contentHashCode()
        }
    }

    fun build(type: Int, seq: Int, payload: ByteArray): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write(type)
            write(seq and 0x01)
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

    fun init(seq: Int = 0): ByteArray = build(TYPE_CMD1, seq, byteArrayOf(0x00, 0x00))

    fun ack(receivedSeq: Int): ByteArray =
        build(TYPE_ACK, if (receivedSeq == 0) 1 else 0, ByteArray(0))

    /** Yêu cầu firmware trả về tên model chính xác của tai nghe Sony (phòng trường hợp user đổi tên Bluetooth). */
    fun deviceInfoModelRequest(seq: Int = 1): ByteArray =
        build(TYPE_CMD1, seq and 1, byteArrayOf(CMD_DEVICE_INFO_GET.toByte(), INFO_TYPE_MODEL_NAME.toByte()))

    fun deviceInfoModelCommand(): RawCommand =
        RawCommand(TYPE_CMD1, byteArrayOf(CMD_DEVICE_INFO_GET.toByte(), INFO_TYPE_MODEL_NAME.toByte()))

    /**
     * Danh sách lệnh hỏi pin ưu tiên đúng kiểu tai nghe, phủ toàn bộ biến thể V1 & V2.
     * Nếu truyền preferredScheme (đã từng thành công với tai nghe này), đưa 2 lệnh trúng đích lên đầu
     * để lần kết nối sau đọc pin trong ~30-80ms thay vì dò lại cả 12 lệnh.
     */
    fun batteryCommandSpecs(preferSingle: Boolean = false, preferredScheme: String? = null): List<RawCommand> {
        val v2Cmd1_22 = if (preferSingle) {
            listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_SINGLE_V1.toByte())))
        } else {
            listOf(
                RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_DUAL_V2.toByte())),
                RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_CASE_V2.toByte())),
            )
        }
        val v2Cmd2_10 = if (preferSingle) {
            listOf(RawCommand(TYPE_CMD2, byteArrayOf(0x10, BAT_SINGLE_V2.toByte())))
        } else {
            listOf(
                RawCommand(TYPE_CMD2, byteArrayOf(0x10, BAT_DUAL_V2.toByte())),
                RawCommand(TYPE_CMD2, byteArrayOf(0x10, BAT_CASE_V2.toByte())),
            )
        }
        val v1Cmd1_10 = if (preferSingle) {
            listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_SINGLE_V1.toByte())))
        } else {
            listOf(
                RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_DUAL_V1.toByte())),
                RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_CASE_V1.toByte())),
            )
        }
        val v1Cmd1_22 = if (preferSingle) {
            listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_SINGLE_V1.toByte())))
        } else {
            listOf(
                RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_DUAL_V1.toByte())),
                RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_CASE_V1.toByte())),
            )
        }
        val v2Cmd1_10 = if (preferSingle) {
            listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_SINGLE_V2.toByte())))
        } else {
            listOf(
                RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_DUAL_V2.toByte())),
                RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_CASE_V2.toByte())),
            )
        }

        val ordered = LinkedHashSet<RawCommand>()
        when (preferredScheme) {
            "V2_CMD1_22" -> ordered.addAll(v2Cmd1_22)
            "V2_CMD2_10" -> ordered.addAll(v2Cmd2_10)
            "V1_CMD1_10" -> ordered.addAll(v1Cmd1_10)
            "V1_CMD1_22" -> ordered.addAll(v1Cmd1_22)
            "V2_CMD1_10" -> ordered.addAll(v2Cmd1_10)
        }

        if (preferSingle) {
            ordered.addAll(v1Cmd1_10)
            ordered.addAll(v2Cmd1_22)
            ordered.addAll(v2Cmd2_10)
            ordered.addAll(v2Cmd1_10)
            // Fallback in case a renamed headphone is actually True Wireless
            ordered.add(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_DUAL_V2.toByte())))
            ordered.add(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_CASE_V2.toByte())))
            ordered.add(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_DUAL_V1.toByte())))
            ordered.add(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_CASE_V1.toByte())))
        } else {
            ordered.addAll(v2Cmd1_22)
            ordered.addAll(v2Cmd2_10)
            ordered.addAll(v1Cmd1_10)
            ordered.addAll(v1Cmd1_22)
            ordered.addAll(v2Cmd1_10)
            ordered.add(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_SINGLE_V1.toByte())))
            ordered.add(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_SINGLE_V1.toByte())))
        }
        return ordered.toList()
    }

    /** Suy ra scheme pin đã thành công để lưu cache cho các lần kết nối sau. */
    fun inferBatteryScheme(frameType: Int, payload: ByteArray): String? {
        if (payload.size < 2) return null
        val cmd = payload[0].toInt() and 0xFF
        val inquired = payload[1].toInt() and 0xFF
        val isV2Type = inquired == BAT_SINGLE_V2 || inquired == BAT_DUAL_V2 || inquired == BAT_CASE_V2
        return when {
            (cmd == 0x23 || cmd == 0x25) && isV2Type -> "V2_CMD1_22"
            (cmd == 0x23 || cmd == 0x25) -> "V1_CMD1_22"
            (cmd == 0x11 || cmd == 0x13) && frameType == TYPE_CMD2 && isV2Type -> "V2_CMD2_10"
            (cmd == 0x11 || cmd == 0x13) && isV2Type -> "V2_CMD1_10"
            (cmd == 0x11 || cmd == 0x13) -> "V1_CMD1_10"
            else -> null
        }
    }

    /**
     * Chỉ gửi đúng 1-2 lệnh thuộc scheme đã được tai nghe phản hồi khi polling định kỳ.
     * Tránh spam opcode không hỗ trợ khiến firmware Sony reset/ngắt kết nối RFCOMM.
     */
    fun targetedBatteryCommands(preferSingle: Boolean = false, scheme: String? = null): List<RawCommand> {
        return when (scheme) {
            "V2_CMD1_22" -> if (preferSingle) {
                listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_SINGLE_V1.toByte())))
            } else {
                listOf(
                    RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_DUAL_V2.toByte())),
                    RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_CASE_V2.toByte())),
                )
            }
            "V2_CMD2_10" -> if (preferSingle) {
                listOf(RawCommand(TYPE_CMD2, byteArrayOf(0x10, BAT_SINGLE_V2.toByte())))
            } else {
                listOf(
                    RawCommand(TYPE_CMD2, byteArrayOf(0x10, BAT_DUAL_V2.toByte())),
                    RawCommand(TYPE_CMD2, byteArrayOf(0x10, BAT_CASE_V2.toByte())),
                )
            }
            "V1_CMD1_10" -> if (preferSingle) {
                listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_SINGLE_V1.toByte())))
            } else {
                listOf(
                    RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_DUAL_V1.toByte())),
                    RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_CASE_V1.toByte())),
                )
            }
            "V1_CMD1_22" -> if (preferSingle) {
                listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_SINGLE_V1.toByte())))
            } else {
                listOf(
                    RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_DUAL_V1.toByte())),
                    RawCommand(TYPE_CMD1, byteArrayOf(0x22, BAT_CASE_V1.toByte())),
                )
            }
            "V2_CMD1_10" -> if (preferSingle) {
                listOf(RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_SINGLE_V2.toByte())))
            } else {
                listOf(
                    RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_DUAL_V2.toByte())),
                    RawCommand(TYPE_CMD1, byteArrayOf(0x10, BAT_CASE_V2.toByte())),
                )
            }
            else -> batteryCommandSpecs(preferSingle).take(4)
        }
    }

    /** Giữ lại helper cũ để tương thích test/code cũ. */
    fun batteryRequests(startSeq: Int, preferSingle: Boolean = false): List<ByteArray> {
        var s = startSeq
        return batteryCommandSpecs(preferSingle).map { spec ->
            build(spec.type, s++ and 1, spec.payload)
        }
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

    /** Đọc 1 khung hợp lệ từ RFCOMM stream (blocking). Tự bỏ qua gói hỏng/sai checksum. */
    fun readFrame(input: InputStream): Frame? {
        while (true) {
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
                if (b == START) {
                    // Resync if a new frame started unexpectedly
                    buf.reset()
                    escaped = false
                    continue
                }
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
            if (d.size < 7) continue

            val payloadLen = ByteBuffer.wrap(d, 2, 4).int
            if (payloadLen < 0 || 6 + payloadLen + 1 > d.size) continue

            var sum = 0
            for (i in 0 until d.size - 1) {
                sum = (sum + (d[i].toInt() and 0xFF)) and 0xFF
            }
            val expectedSum = d[d.size - 1].toInt() and 0xFF
            if (sum != expectedSum) continue

            return Frame(
                type = d[0].toInt() and 0xFF,
                seq = d[1].toInt() and 0xFF,
                payload = d.copyOfRange(6, 6 + payloadLen),
            )
        }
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
     *
     * Quan trọng khi chỉ xài 1 tai:
     * Firmware Sony trả về level == 0 (kèm status == 0 / không sạc) hoặc 0xFF cho tai nghe đang tắt/ngắt kết nối.
     * Ta lọc thành -1 để popup chỉ hiện đúng 1 tai đang dùng và hộp sạc (nếu hộp sạc có báo pin).
     */
    fun parseBattery(payload: ByteArray, current: BatteryState): BatteryState? {
        if (payload.size < 4) return null
        val cmd = payload[0].toInt() and 0xFF
        if (cmd != 0x11 && cmd != 0x13 && cmd != 0x23 && cmd != 0x25) return null

        fun rawByte(i: Int) = payload[i].toInt() and 0xFF

        /**
         * Giá trị hợp lệ cho tai nghe/hộp sạc:
         * - 0xFF hoặc > 100 -> -1 (không khả dụng)
         * - 0% mà KHÔNG sạc (status == 0 hoặc khác 1) -> -1 (tai nghe đang tắt/ngắt kết nối trong Sony firmware)
         */
        fun validLevel(level: Int, status: Int): Int {
            if (level !in 0..100) return -1
            if (level == 0 && status != STATUS_CHARGING) return -1
            return level
        }

        fun isChargingStatus(level: Int, status: Int): Boolean {
            return level >= 0 && status == STATUS_CHARGING
        }

        return when (rawByte(1)) {
            BAT_SINGLE_V1, BAT_SINGLE_V2 -> {
                val rawLvl = rawByte(2)
                val status = rawByte(3)
                val lvl = validLevel(rawLvl, status)
                current.copy(
                    single = lvl,
                    singleCharging = isChargingStatus(lvl, status),
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            BAT_DUAL_V1, BAT_DUAL_V2 -> {
                if (payload.size < 6) return null
                val rawL = rawByte(2)
                val statusL = rawByte(3)
                val rawR = rawByte(4)
                val statusR = rawByte(5)
                val l = validLevel(rawL, statusL)
                val r = validLevel(rawR, statusR)
                current.copy(
                    left = l,
                    leftCharging = isChargingStatus(l, statusL),
                    right = r,
                    rightCharging = isChargingStatus(r, statusR),
                    dualStatusReceived = true,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            BAT_CASE_V1, BAT_CASE_V2 -> {
                val rawC = rawByte(2)
                val statusC = rawByte(3)
                val c = validLevel(rawC, statusC)
                current.copy(
                    case = c,
                    caseCharging = isChargingStatus(c, statusC),
                    caseStatusReceived = true,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            else -> null
        }
    }
}
