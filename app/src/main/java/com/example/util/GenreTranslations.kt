package com.example.util

/**
 * Hand-written genre / category names. Machine translation is weak on single words
 * ("Thriller", "Western"), so the common ones are looked up here first and anything
 * missing falls through to ML Kit.
 */
object GenreTranslations {

    private val fa: Map<String, String> = mapOf(
        "all" to "همه",
        "action" to "اکشن",
        "adventure" to "ماجراجویی",
        "animation" to "انیمیشن",
        "anime" to "انیمه",
        "biography" to "زندگی‌نامه",
        "comedy" to "کمدی",
        "crime" to "جنایی",
        "crime drama" to "درام جنایی",
        "documentary" to "مستند",
        "drama" to "درام",
        "family" to "خانوادگی",
        "fantasy" to "فانتزی",
        "film-noir" to "فیلم نوآر",
        "film noir" to "فیلم نوآر",
        "game show" to "مسابقه‌ای",
        "history" to "تاریخی",
        "historical" to "تاریخی",
        "horror" to "ترسناک",
        "kids" to "کودکان",
        "legal" to "حقوقی",
        "magic" to "جادویی",
        "martial arts" to "هنرهای رزمی",
        "mecha" to "مکا",
        "medical" to "پزشکی",
        "music" to "موسیقی",
        "musical" to "موزیکال",
        "mystery" to "معمایی",
        "news" to "اخبار",
        "political" to "سیاسی",
        "psychological" to "روانشناختی",
        "reality" to "رئالیتی",
        "reality-tv" to "رئالیتی",
        "romance" to "عاشقانه",
        "romantic comedy" to "کمدی عاشقانه",
        "rom-com" to "کمدی عاشقانه",
        "school" to "مدرسه‌ای",
        "sci-fi" to "علمی‌تخیلی",
        "science fiction" to "علمی‌تخیلی",
        "sci-fi & fantasy" to "علمی‌تخیلی و فانتزی",
        "short" to "کوتاه",
        "slice of life" to "برشی از زندگی",
        "sport" to "ورزشی",
        "sports" to "ورزشی",
        "superhero" to "ابرقهرمانی",
        "supernatural" to "ماوراءالطبیعه",
        "survival" to "بقا",
        "suspense" to "تعلیق",
        "talk show" to "گفت‌وگوی تلویزیونی",
        "teen" to "نوجوان",
        "thriller" to "هیجان‌انگیز",
        "tv movie" to "فیلم تلویزیونی",
        "war" to "جنگی",
        "war & politics" to "جنگ و سیاست",
        "western" to "وسترن",
        "action & adventure" to "اکشن و ماجراجویی",
        "coming-of-age" to "بلوغ",
        "disaster" to "فاجعه",
        "epic" to "حماسی",
        "holiday" to "تعطیلات",
        "shounen" to "شونن",
        "shoujo" to "شوجو",
        "isekai" to "ایسکای"
    )

    /** Returns the hand-written translation for [name] in [lang], or null if we have none. */
    fun lookup(lang: String, name: String): String? {
        val key = name.trim().lowercase()
        return when (lang) {
            "fa" -> fa[key]
            else -> null
        }
    }
}
