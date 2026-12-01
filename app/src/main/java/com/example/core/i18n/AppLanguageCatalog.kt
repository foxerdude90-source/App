package com.example.core.i18n

import java.util.Locale

/**
 * Supported application language metadata with native script identity,
 * region subtitle, RTL flag, and search keywords.
 */
data class AppLanguage(
    val tag: String,
    val shortCode: String,
    val nativeName: String,
    val englishName: String,
    val regionLabel: String,
    val scriptGlyph: String,
    val isRtl: Boolean = false,
    val isFeatured: Boolean = false,
    val searchKeywords: String = "",
)

object AppLanguageCatalog {

    val allLanguages: List<AppLanguage> = listOf(
        AppLanguage(
            tag = "en",
            shortCode = "EN",
            nativeName = "English",
            englishName = "English",
            regionLabel = "Global",
            scriptGlyph = "Aa",
            isFeatured = true,
            searchKeywords = "english us uk global default",
        ),
        AppLanguage(
            tag = "hi",
            shortCode = "HI",
            nativeName = "हिन्दी",
            englishName = "Hindi",
            regionLabel = "भारत",
            scriptGlyph = "अ",
            isFeatured = true,
            searchKeywords = "hindi india devanagari bharat",
        ),
        AppLanguage(
            tag = "zh-CN",
            shortCode = "中文",
            nativeName = "中文 (简体)",
            englishName = "Chinese (Simplified)",
            regionLabel = "中国大陆",
            scriptGlyph = "中",
            isFeatured = true,
            searchKeywords = "chinese mandarin simplified china zh cn hanzi",
        ),
        AppLanguage(
            tag = "zh-TW",
            shortCode = "繁中",
            nativeName = "中文 (繁體)",
            englishName = "Chinese (Traditional)",
            regionLabel = "台灣 / 香港",
            scriptGlyph = "繁",
            searchKeywords = "chinese traditional taiwan hong kong zh tw",
        ),
        AppLanguage(
            tag = "ja",
            shortCode = "JA",
            nativeName = "日本語",
            englishName = "Japanese",
            regionLabel = "日本",
            scriptGlyph = "あ",
            isFeatured = true,
            searchKeywords = "japanese nihongo japan jp",
        ),
        AppLanguage(
            tag = "ko",
            shortCode = "KO",
            nativeName = "한국어",
            englishName = "Korean",
            regionLabel = "대한민국",
            scriptGlyph = "한",
            isFeatured = true,
            searchKeywords = "korean hangul korea kr",
        ),
        AppLanguage(
            tag = "pl",
            shortCode = "PL",
            nativeName = "Polski",
            englishName = "Polish",
            regionLabel = "Polska",
            scriptGlyph = "Ł",
            isFeatured = true,
            searchKeywords = "polish polska poland pl",
        ),
        AppLanguage(
            tag = "es",
            shortCode = "ES",
            nativeName = "Español",
            englishName = "Spanish",
            regionLabel = "España / LATAM",
            scriptGlyph = "Ñ",
            searchKeywords = "spanish espanol spain mexico latin",
        ),
        AppLanguage(
            tag = "fr",
            shortCode = "FR",
            nativeName = "Français",
            englishName = "French",
            regionLabel = "France",
            scriptGlyph = "Ç",
            searchKeywords = "french francais france canada",
        ),
        AppLanguage(
            tag = "de",
            shortCode = "DE",
            nativeName = "Deutsch",
            englishName = "German",
            regionLabel = "Deutschland",
            scriptGlyph = "Ü",
            searchKeywords = "german deutsch germany austria",
        ),
        AppLanguage(
            tag = "pt",
            shortCode = "PT",
            nativeName = "Português",
            englishName = "Portuguese",
            regionLabel = "Brasil / Portugal",
            scriptGlyph = "Ã",
            searchKeywords = "portuguese portugues brazil brasil portugal",
        ),
        AppLanguage(
            tag = "ru",
            shortCode = "RU",
            nativeName = "Русский",
            englishName = "Russian",
            regionLabel = "Россия",
            scriptGlyph = "Я",
            searchKeywords = "russian russkiy russia cyrillic",
        ),
        AppLanguage(
            tag = "ar",
            shortCode = "AR",
            nativeName = "العربية",
            englishName = "Arabic",
            regionLabel = "العالم العربي",
            scriptGlyph = "ع",
            isRtl = true,
            searchKeywords = "arabic arabia saudi egypt uae rtl",
        ),
        AppLanguage(
            tag = "id",
            shortCode = "ID",
            nativeName = "Bahasa Indonesia",
            englishName = "Indonesian",
            regionLabel = "Indonesia",
            scriptGlyph = "ID",
            searchKeywords = "indonesian bahasa indonesia",
        ),
        AppLanguage(
            tag = "tr",
            shortCode = "TR",
            nativeName = "Türkçe",
            englishName = "Turkish",
            regionLabel = "Türkiye",
            scriptGlyph = "Ş",
            searchKeywords = "turkish turkce turkey turkiye",
        ),
        AppLanguage(
            tag = "vi",
            shortCode = "VI",
            nativeName = "Tiếng Việt",
            englishName = "Vietnamese",
            regionLabel = "Việt Nam",
            scriptGlyph = "Đ",
            searchKeywords = "vietnamese tieng viet vietnam",
        ),
        AppLanguage(
            tag = "it",
            shortCode = "IT",
            nativeName = "Italiano",
            englishName = "Italian",
            regionLabel = "Italia",
            scriptGlyph = "IT",
            searchKeywords = "italian italiano italy italia",
        ),
        AppLanguage(
            tag = "th",
            shortCode = "TH",
            nativeName = "ภาษาไทย",
            englishName = "Thai",
            regionLabel = "ประเทศไทย",
            scriptGlyph = "ก",
            searchKeywords = "thai thailand phasa thai",
        ),
        AppLanguage(
            tag = "bn",
            shortCode = "BN",
            nativeName = "বাংলা",
            englishName = "Bengali",
            regionLabel = "বাংলাদেশ / ভারত",
            scriptGlyph = "অ",
            searchKeywords = "bengali bangla bangladesh kolkata",
        ),
        AppLanguage(
            tag = "ur",
            shortCode = "UR",
            nativeName = "اردو",
            englishName = "Urdu",
            regionLabel = "پاکستان / بھارت",
            scriptGlyph = "اُ",
            isRtl = true,
            searchKeywords = "urdu pakistan india rtl",
        ),
        AppLanguage(
            tag = "nl",
            shortCode = "NL",
            nativeName = "Nederlands",
            englishName = "Dutch",
            regionLabel = "Nederland",
            scriptGlyph = "NL",
            searchKeywords = "dutch nederlands netherlands belgium",
        ),
        AppLanguage(
            tag = "uk",
            shortCode = "UK",
            nativeName = "Українська",
            englishName = "Ukrainian",
            regionLabel = "Україна",
            scriptGlyph = "Ї",
            searchKeywords = "ukrainian ukraine ukrainska",
        ),
        AppLanguage(
            tag = "fil",
            shortCode = "FIL",
            nativeName = "Filipino",
            englishName = "Filipino (Tagalog)",
            regionLabel = "Pilipinas",
            scriptGlyph = "PH",
            searchKeywords = "filipino tagalog philippines pilipinas",
        ),
        AppLanguage(
            tag = "ms",
            shortCode = "MS",
            nativeName = "Bahasa Melayu",
            englishName = "Malay",
            regionLabel = "Malaysia",
            scriptGlyph = "MY",
            searchKeywords = "malay melayu malaysia singapore",
        ),
        AppLanguage(
            tag = "sv",
            shortCode = "SV",
            nativeName = "Svenska",
            englishName = "Swedish",
            regionLabel = "Sverige",
            scriptGlyph = "Å",
            searchKeywords = "swedish svenska sweden sverige",
        ),
        AppLanguage(
            tag = "el",
            shortCode = "EL",
            nativeName = "Ελληνικά",
            englishName = "Greek",
            regionLabel = "Ελλάδα",
            scriptGlyph = "Ω",
            searchKeywords = "greek ellinika greece hellas",
        ),
    )

    val defaultLanguage: AppLanguage = allLanguages.first()

    val featuredLanguages: List<AppLanguage> = allLanguages.filter { it.isFeatured }

    fun findByTag(tag: String?): AppLanguage {
        if (tag.isNullOrBlank()) return defaultLanguage
        val normalized = tag.trim().replace('_', '-')
        return allLanguages.firstOrNull { it.tag.equals(normalized, ignoreCase = true) }
            ?: allLanguages.firstOrNull {
                it.tag.substringBefore('-').equals(normalized.substringBefore('-'), ignoreCase = true)
            }
            ?: defaultLanguage
    }

    fun detectBestSystemLanguage(locale: Locale = Locale.getDefault()): AppLanguage {
        val lang = locale.language.lowercase(Locale.US)
        val country = locale.country.uppercase(Locale.US)
        if (lang == "zh") {
            return if (country in setOf("TW", "HK", "MO") || locale.script.equals("Hant", ignoreCase = true)) {
                findByTag("zh-TW")
            } else {
                findByTag("zh-CN")
            }
        }
        if (lang == "tl") return findByTag("fil")
        if (lang == "in") return findByTag("id")
        return findByTag(lang)
    }

    fun filterLanguages(query: String): List<AppLanguage> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return allLanguages
        return allLanguages.filter { lang ->
            lang.nativeName.lowercase(Locale.ROOT).contains(q) ||
                lang.englishName.lowercase(Locale.ROOT).contains(q) ||
                lang.regionLabel.lowercase(Locale.ROOT).contains(q) ||
                lang.tag.lowercase(Locale.ROOT).contains(q) ||
                lang.shortCode.lowercase(Locale.ROOT).contains(q) ||
                lang.searchKeywords.lowercase(Locale.ROOT).contains(q)
        }
    }
}
