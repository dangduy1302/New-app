package com.example.bluetooth

/**
 * Kiểu dáng thiết bị âm thanh không dây Sony.
 * - TRUE_WIRELESS: Tai nghe true wireless có 2 tai riêng biệt và hộp sạc (WF-*, LinkBuds, INZONE Buds).
 * - OVER_EAR: Tai nghe chụp tai / on-ear (WH-*, ULT WEAR, MDR-*, INZONE H*).
 * - NECKBAND: Tai nghe vòng cổ không dây (WI-*).
 */
enum class SonyFormFactor {
    TRUE_WIRELESS,
    OVER_EAR,
    NECKBAND,
}

data class SonyDeviceInfo(
    /** Tên hiển thị chuẩn của hãng, ví dụ: "Sony WF-1000XM5", "Sony WH-1000XM4", "Sony LinkBuds S". */
    val displayName: String,
    /** Mã model gốc (không kèm chữ Sony), ví dụ: "WF-1000XM5". */
    val modelCode: String,
    /** Dòng sản phẩm để hiển thị badge ngắn, ví dụ: "WF", "WH", "WI", "LinkBuds", "ULT", "INZONE". */
    val seriesTag: String,
    /** Kiểu dáng tai nghe để chọn bố cục popup và hình minh họa phù hợp. */
    val formFactor: SonyFormFactor,
    /** True nếu nhận diện chắc chắn là model Sony; false nếu chỉ nhận diện qua Sony RFCOMM UUID. */
    val isExactModelMatch: Boolean = true,
)

/**
 * Bộ nhận diện tất cả tai nghe không dây chính hãng Sony (loại trừ loa Sony SRS/HT/ULT Field và thiết bị hãng khác).
 */
object SonyDeviceCatalog {

    private data class ModelEntry(
        val patterns: List<String>,
        val modelCode: String,
        val displayName: String,
        val seriesTag: String,
        val formFactor: SonyFormFactor,
    )

    // Từ khóa các dòng loa Sony cần loại trừ (app chỉ hỗ trợ tai nghe không dây Sony).
    private val EXCLUDED_SPEAKER_REGEX = Regex(
        """\b(SRS|HT|GTK|MHC|SHAKE|LSPX|ULT\s*FIELD|ULT\s*TOWER|XG\d|XP\d|XV\d|XB\d{2,3}\b(?!.*WH|.*WF|.*WI|.*MDR))""",
        RegexOption.IGNORE_CASE,
    )

    // Danh mục chi tiết các model tai nghe không dây phổ biến của Sony (ưu tiên mã cụ thể trước).
    private val KNOWN_MODELS: List<ModelEntry> = listOf(
        // --- WF Series (True Wireless Earbuds) ---
        ModelEntry(listOf("WF-1000XM6", "WF1000XM6"), "WF-1000XM6", "Sony WF-1000XM6", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-1000XM5", "WF1000XM5"), "WF-1000XM5", "Sony WF-1000XM5", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-1000XM4", "WF1000XM4"), "WF-1000XM4", "Sony WF-1000XM4", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-1000XM3", "WF1000XM3"), "WF-1000XM3", "Sony WF-1000XM3", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-1000X", "WF1000X"), "WF-1000X", "Sony WF-1000X", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-C710N", "WFC710N"), "WF-C710N", "Sony WF-C710N", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-C700N", "WFC700N"), "WF-C700N", "Sony WF-C700N", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-C510", "WFC510"), "WF-C510", "Sony WF-C510", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-C500", "WFC500"), "WF-C500", "Sony WF-C500", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-LS910N", "WFLS910N", "LinkBuds Fit"), "WF-LS910N", "Sony LinkBuds Fit", "LinkBuds", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-LS900N", "WFLS900N", "LinkBuds S"), "WF-LS900N", "Sony LinkBuds S", "LinkBuds", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-L910", "WFL910", "LinkBuds Open"), "WF-L910", "Sony LinkBuds Open", "LinkBuds", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-L900", "WFL900"), "WF-L900", "Sony LinkBuds", "LinkBuds", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-SP800N", "WFSP800N"), "WF-SP800N", "Sony WF-SP800N", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-SP700N", "WFSP700N"), "WF-SP700N", "Sony WF-SP700N", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-SP900", "WFSP900"), "WF-SP900", "Sony WF-SP900", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-XB700", "WFXB700"), "WF-XB700", "Sony WF-XB700", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-H800", "WFH800"), "WF-H800", "Sony WF-H800", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("WF-G700N", "WFG700N", "INZONE Buds"), "WF-G700N", "Sony INZONE Buds", "INZONE", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("YY2985", "YY2982", "YY2963"), "WF-1000XM5", "Sony WF-1000XM5", "WF", SonyFormFactor.TRUE_WIRELESS),
        ModelEntry(listOf("YY2948"), "WF-1000XM4", "Sony WF-1000XM4", "WF", SonyFormFactor.TRUE_WIRELESS),

        // --- WH Series & ULT WEAR & INZONE Headsets (Over-Ear / On-Ear) ---
        ModelEntry(listOf("WH-1000XM6", "WH1000XM6"), "WH-1000XM6", "Sony WH-1000XM6", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-1000XM5", "WH1000XM5"), "WH-1000XM5", "Sony WH-1000XM5", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-1000XM4", "WH1000XM4"), "WH-1000XM4", "Sony WH-1000XM4", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-1000XM3", "WH1000XM3"), "WH-1000XM3", "Sony WH-1000XM3", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-1000XM2", "WH1000XM2"), "WH-1000XM2", "Sony WH-1000XM2", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-1000X", "MDR1000X"), "MDR-1000X", "Sony MDR-1000X", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-ULT900N", "WHULT900N", "ULT WEAR", "ULTWEAR"), "ULT WEAR", "Sony ULT WEAR", "ULT", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH720N", "WHCH720N"), "WH-CH720N", "Sony WH-CH720N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH710N", "WHCH710N"), "WH-CH710N", "Sony WH-CH710N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH700N", "WHCH700N"), "WH-CH700N", "Sony WH-CH700N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH520", "WHCH520"), "WH-CH520", "Sony WH-CH520", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH510", "WHCH510"), "WH-CH510", "Sony WH-CH510", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH500", "WHCH500"), "WH-CH500", "Sony WH-CH500", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-CH400", "WHCH400"), "WH-CH400", "Sony WH-CH400", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-XB910N", "WHXB910N"), "WH-XB910N", "Sony WH-XB910N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-XB900N", "WHXB900N"), "WH-XB900N", "Sony WH-XB900N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-XB700", "WHXB700"), "WH-XB700", "Sony WH-XB700", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-H910N", "WHH910N"), "WH-H910N", "Sony WH-H910N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-H900N", "WHH900N"), "WH-H900N", "Sony WH-H900N", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-H810", "WHH810"), "WH-H810", "Sony WH-H810", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-H800", "WHH800"), "WH-H800", "Sony WH-H800", "WH", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-G900N", "INZONE H9"), "INZONE H9", "Sony INZONE H9", "INZONE", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-G700", "INZONE H7"), "INZONE H7", "Sony INZONE H7", "INZONE", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("WH-G500", "INZONE H5"), "INZONE H5", "Sony INZONE H5", "INZONE", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-XB950N1"), "MDR-XB950N1", "Sony MDR-XB950N1", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-XB950B1"), "MDR-XB950B1", "Sony MDR-XB950B1", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-XB950BT"), "MDR-XB950BT", "Sony MDR-XB950BT", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-XB650BT"), "MDR-XB650BT", "Sony MDR-XB650BT", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-ZX770BN"), "MDR-ZX770BN", "Sony MDR-ZX770BN", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-ZX770BT"), "MDR-ZX770BT", "Sony MDR-ZX770BT", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-ZX330BT"), "MDR-ZX330BT", "Sony MDR-ZX330BT", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-ZX220BT"), "MDR-ZX220BT", "Sony MDR-ZX220BT", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("MDR-H600A"), "MDR-H600A", "Sony MDR-H600A", "MDR", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("h.ear on 3", "h.ear on 2", "h.ear on"), "h.ear on", "Sony h.ear on", "h.ear", SonyFormFactor.OVER_EAR),
        ModelEntry(listOf("YY2954"), "WH-1000XM5", "Sony WH-1000XM5", "WH", SonyFormFactor.OVER_EAR),

        // --- WI Series (Neckband Wireless Earphones) ---
        ModelEntry(listOf("WI-1000XM2", "WI1000XM2"), "WI-1000XM2", "Sony WI-1000XM2", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-1000X", "WI1000X"), "WI-1000X", "Sony WI-1000X", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-C600N", "WIC600N"), "WI-C600N", "Sony WI-C600N", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-C400", "WIC400"), "WI-C400", "Sony WI-C400", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-C310", "WIC310"), "WI-C310", "Sony WI-C310", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-C200", "WIC200"), "WI-C200", "Sony WI-C200", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-C100", "WIC100"), "WI-C100", "Sony WI-C100", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-SP600N", "WISP600N"), "WI-SP600N", "Sony WI-SP600N", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-SP510", "WISP510"), "WI-SP510", "Sony WI-SP510", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-SP500", "WISP500"), "WI-SP500", "Sony WI-SP500", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-XB400", "WIXB400"), "WI-XB400", "Sony WI-XB400", "WI", SonyFormFactor.NECKBAND),
        ModelEntry(listOf("WI-H700", "WIH700"), "WI-H700", "Sony WI-H700", "WI", SonyFormFactor.NECKBAND),
    )

    // Regex dự phòng cho các model Sony mới hơn chưa có trong danh sách cố định.
    private val GENERIC_WF_REGEX = Regex("""\b(WF-?[A-Z]{0,3}\d{3,4}[A-Z0-9]*)\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_WH_REGEX = Regex("""\b(WH-?[A-Z]{0,3}\d{3,4}[A-Z0-9]*)\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_WI_REGEX = Regex("""\b(WI-?[A-Z]{0,3}\d{3,4}[A-Z0-9]*)\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_MDR_REGEX = Regex("""\b(MDR-?[A-Z]{0,3}\d{3,4}[A-Z0-9]*)\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_LINKBUDS_REGEX = Regex("""\b(LinkBuds(?:\s+(?:S|Fit|Open|Pulse|\d+))?)\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_INZONE_REGEX = Regex("""\b(INZONE\s+(?:Buds|H\d+[A-Z]?))\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_FLOAT_RUN_REGEX = Regex("""\b(Float\s*Run)\b""", RegexOption.IGNORE_CASE)
    private val GENERIC_ULT_REGEX = Regex("""\b(ULT\s*WEAR)\b""", RegexOption.IGNORE_CASE)

    /** Danh sách mẫu dùng để thử nghiệm nhanh các dòng tai nghe Sony trong tab Popup. */
    val previewPresets: List<SonyDeviceInfo> = listOf(
        SonyDeviceInfo("Sony WF-1000XM5", "WF-1000XM5", "WF", SonyFormFactor.TRUE_WIRELESS),
        SonyDeviceInfo("Sony WF-1000XM4", "WF-1000XM4", "WF", SonyFormFactor.TRUE_WIRELESS),
        SonyDeviceInfo("Sony LinkBuds S", "WF-LS900N", "LinkBuds", SonyFormFactor.TRUE_WIRELESS),
        SonyDeviceInfo("Sony WH-1000XM5", "WH-1000XM5", "WH", SonyFormFactor.OVER_EAR),
        SonyDeviceInfo("Sony ULT WEAR", "ULT WEAR", "ULT", SonyFormFactor.OVER_EAR),
        SonyDeviceInfo("Sony WI-1000XM2", "WI-1000XM2", "WI", SonyFormFactor.NECKBAND),
    )

    /**
     * Nhận diện thiết bị Bluetooth có phải tai nghe không dây của Sony hay không.
     *
     * @param rawName Tên Bluetooth hiển thị của thiết bị (có thể đã bị người dùng đổi tên).
     * @param hasSonyUuid True nếu thiết bị công bố UUID giao thức Sony Headphones/Sound Connect.
     * @param firmwareModelName Tên model đọc trực tiếp từ firmware qua RFCOMM (nếu đã kết nối).
     */
    fun identify(
        rawName: String?,
        hasSonyUuid: Boolean = false,
        firmwareModelName: String? = null,
    ): SonyDeviceInfo? {
        // Ưu tiên 1: Model thật đọc từ firmware qua Sony RFCOMM (chính xác kể cả khi user đổi tên Bluetooth).
        if (!firmwareModelName.isNullOrBlank()) {
            matchByName(firmwareModelName)?.let { return it }
        }

        // Ưu tiên 2: Tên Bluetooth hiện tại của thiết bị.
        if (!rawName.isNullOrBlank()) {
            val cleaned = cleanDeviceName(rawName)
            if (isExcludedSpeaker(cleaned)) return null
            matchByName(cleaned)?.let { return it }
        }

        // Ưu tiên 3: Thiết bị có UUID phần cứng độc quyền của Sony Headphones/Sound Connect (ví dụ tai nghe đã đổi tên).
        if (hasSonyUuid) {
            val cleaned = cleanDeviceName(rawName.orEmpty())
            val fallbackName = when {
                cleaned.isEmpty() -> "Sony Audio"
                cleaned.startsWith("Sony", ignoreCase = true) -> cleaned
                else -> "Sony $cleaned"
            }
            return SonyDeviceInfo(
                displayName = fallbackName,
                modelCode = cleaned.ifEmpty { "SONY" },
                seriesTag = "SONY",
                formFactor = SonyFormFactor.TRUE_WIRELESS,
                isExactModelMatch = false,
            )
        }

        return null
    }

    /** Chuẩn hóa tên Bluetooth (bỏ tiền tố "LE_", "LE-", khoảng trắng thừa). */
    fun cleanDeviceName(raw: String): String {
        return raw.trim()
            .replace(Regex("""^LE[\s_-]+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun isExcludedSpeaker(name: String): Boolean {
        if (name.contains("WF-", true) || name.contains("WH-", true) || name.contains("WI-", true) ||
            name.contains("MDR-", true) || name.contains("LinkBuds", true) || name.contains("ULT WEAR", true)
        ) {
            return false
        }
        return EXCLUDED_SPEAKER_REGEX.containsMatchIn(name)
    }

    private fun matchByName(raw: String): SonyDeviceInfo? {
        val name = cleanDeviceName(raw)
        if (name.isEmpty() || isExcludedSpeaker(name)) return null

        val compact = name.replace(" ", "").replace("-", "").lowercase()

        // So khớp danh mục model chính xác trước.
        for (entry in KNOWN_MODELS) {
            for (pattern in entry.patterns) {
                val patternCompact = pattern.replace(" ", "").replace("-", "").lowercase()
                if (name.contains(pattern, ignoreCase = true) || compact.contains(patternCompact)) {
                    return SonyDeviceInfo(
                        displayName = entry.displayName,
                        modelCode = entry.modelCode,
                        seriesTag = entry.seriesTag,
                        formFactor = entry.formFactor,
                        isExactModelMatch = true,
                    )
                }
            }
        }

        // So khớp các pattern dòng sản phẩm Sony để hỗ trợ cả các đời tai nghe mới ra mắt.
        GENERIC_LINKBUDS_REGEX.find(name)?.let {
            val matched = it.groupValues[1].replace(Regex("""\s+"""), " ")
            return SonyDeviceInfo("Sony $matched", matched, "LinkBuds", SonyFormFactor.TRUE_WIRELESS)
        }
        GENERIC_INZONE_REGEX.find(name)?.let {
            val matched = it.groupValues[1].replace(Regex("""\s+"""), " ")
            val isBuds = matched.contains("Buds", ignoreCase = true)
            return SonyDeviceInfo(
                displayName = "Sony $matched",
                modelCode = matched,
                seriesTag = "INZONE",
                formFactor = if (isBuds) SonyFormFactor.TRUE_WIRELESS else SonyFormFactor.OVER_EAR,
            )
        }
        GENERIC_ULT_REGEX.find(name)?.let {
            return SonyDeviceInfo("Sony ULT WEAR", "ULT WEAR", "ULT", SonyFormFactor.OVER_EAR)
        }
        GENERIC_FLOAT_RUN_REGEX.find(name)?.let {
            return SonyDeviceInfo("Sony Float Run", "WI-OE610", "Float", SonyFormFactor.NECKBAND)
        }
        GENERIC_WF_REGEX.find(name)?.let {
            val code = normalizeModelCode(it.groupValues[1], "WF")
            return SonyDeviceInfo("Sony $code", code, "WF", SonyFormFactor.TRUE_WIRELESS)
        }
        GENERIC_WH_REGEX.find(name)?.let {
            val code = normalizeModelCode(it.groupValues[1], "WH")
            return SonyDeviceInfo("Sony $code", code, "WH", SonyFormFactor.OVER_EAR)
        }
        GENERIC_WI_REGEX.find(name)?.let {
            val code = normalizeModelCode(it.groupValues[1], "WI")
            return SonyDeviceInfo("Sony $code", code, "WI", SonyFormFactor.NECKBAND)
        }
        GENERIC_MDR_REGEX.find(name)?.let {
            val code = normalizeModelCode(it.groupValues[1], "MDR")
            return SonyDeviceInfo("Sony $code", code, "MDR", SonyFormFactor.OVER_EAR)
        }

        // Trường hợp thiết bị có tên bắt đầu bằng "Sony" và chứa từ khóa tai nghe.
        if (name.contains("Sony", ignoreCase = true) &&
            (name.contains("Headphone", true) || name.contains("Earbud", true) ||
                name.contains("Headset", true) || name.contains("Earphone", true))
        ) {
            return SonyDeviceInfo(
                displayName = name,
                modelCode = name.removePrefix("Sony").trim(),
                seriesTag = "SONY",
                formFactor = SonyFormFactor.OVER_EAR,
                isExactModelMatch = false,
            )
        }

        return null
    }

    private fun normalizeModelCode(raw: String, prefix: String): String {
        val upper = raw.uppercase()
        return if (upper.startsWith("$prefix-")) {
            upper
        } else {
            "$prefix-${upper.removePrefix(prefix)}"
        }
    }
}
