package com.example.model

enum class AppThemeId(
    val persianTitle: String,
    val subtitle: String,
    val isDark: Boolean
) {
    OBSIDIAN_ORANGE("مشکی و نارنجی", "تم پیش‌فرض پرقدرت", true),
    MIDNIGHT_GOLD("مشکی و طلایی", "لوکس و کنتراست بالا", true),
    COSMIC_VIOLET("شب بنفش", "الهام از فضای استودیویی", true),
    CYBER_BLUE("آبی نئون تیره", "مدرن و تکنولوژیک", true),
    EMERALD_NIGHT("سبز زمردی تیره", "آرامش‌بخش در شب", true),
    CRIMSON_CARBON("سرخ یاقوتی تیره", "جذاب و پرانرژی", true),
    DEEP_TEAL("فیروزه‌ای اقیانوسی", "متعادل و خوانا", true),
    ROSE_GRAPHITE("رز و دودی", "ظریف و متفاوت", true),
    WARM_DAYLIGHT("نارنجی و سفید (روشن)", "مناسب محیط پرنور", false),
    CLEAN_FROST("آبی یخی (روشن)", "مینیمال و شفاف", false)
}

data class LanguageOption(
    val code: String,
    val persianName: String,
    val englishName: String,
    val flagEmoji: String,
    val supportsAuto: Boolean = false
)

object SupportedLanguages {
    val autoDetect = LanguageOption(
        code = "auto",
        persianName = "تشخیص خودکار",
        englishName = "Auto — detect",
        flagEmoji = "🌐",
        supportsAuto = true
    )

    val allTargetLanguages: List<LanguageOption> = listOf(
        LanguageOption("fa", "فارسی", "Persian", "🇮🇷"),
        LanguageOption("en", "انگلیسی", "English", "🇺🇸"),
        LanguageOption("ar", "عربی", "Arabic", "🇸🇦"),
        LanguageOption("tr", "ترکی استانبولی", "Turkish", "🇹🇷"),
        LanguageOption("ku", "کردی", "Kurdish", "☀️"),
        LanguageOption("fr", "فرانسوی", "French", "🇫🇷"),
        LanguageOption("de", "آلمانی", "German", "🇩🇪"),
        LanguageOption("es", "اسپانیایی", "Spanish", "🇪🇸"),
        LanguageOption("ru", "روسی", "Russian", "🇷🇺"),
        LanguageOption("zh", "چینی", "Chinese", "🇨🇳"),
        LanguageOption("ja", "ژاپنی", "Japanese", "🇯🇵"),
        LanguageOption("ko", "کره‌ای", "Korean", "🇰🇷"),
        LanguageOption("hi", "هندی", "Hindi", "🇮🇳"),
        LanguageOption("it", "ایتالیایی", "Italian", "🇮🇹"),
        LanguageOption("pt", "پرتغالی", "Portuguese", "🇵🇹"),
        LanguageOption("ur", "اردو", "Urdu", "🇵🇰")
    )

    val allSourceLanguages: List<LanguageOption> = listOf(autoDetect) + allTargetLanguages

    fun findTarget(code: String): LanguageOption =
        allTargetLanguages.firstOrNull { it.code == code } ?: allTargetLanguages.first()

    fun findSource(code: String): LanguageOption =
        allSourceLanguages.firstOrNull { it.code == code } ?: autoDetect
}

data class ModelLatencyInfo(
    val modelId: String,
    val latencyMs: Long
)

data class UserPreferences(
    val geminiApiKey: String = "",
    val activeApiModel: String = "gemini-2.5-flash-lite",
    val availableModels: List<String> = emptyList(),
    val themeId: AppThemeId = AppThemeId.OBSIDIAN_ORANGE,
    val sourceLanguageCode: String = "auto",
    val targetLanguageCode: String = "fa",
    val slowInternetMode: Boolean = true,
    val continuousAppendMode: Boolean = true,
    val autoScroll: Boolean = true,
    val dualLanguageOutput: Boolean = false,
    val textScalePercent: Int = 100,
    val chunkDurationMs: Int = 1100
)

enum class InputSourceMode {
    MICROPHONE,
    SYSTEM_AUDIO,
    MEDIA_FILE
}

enum class ProcessingState {
    IDLE,
    RECORDING,
    EXTRACTING_AUDIO,
    TRANSCRIBING,
    RETRYING_SLOW_NETWORK,
    COMPLETED,
    ERROR
}

data class SelectedMediaInfo(
    val uriString: String,
    val displayName: String,
    val isVideo: Boolean,
    val sizeBytes: Long
)
