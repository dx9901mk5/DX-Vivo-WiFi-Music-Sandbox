package com.dx.wifimusicsandbox

import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Single source of truth for supported in-app languages and locale application.
 */
object AppLanguages {

    const val PREF_KEY = "app_lang"
    const val TAG_SYSTEM = "system"

    data class LanguageOption(
        val tag: String,
        val nativeName: String
    )

    val SUPPORTED: List<LanguageOption> = listOf(
        LanguageOption("en", "English"),
        LanguageOption("zh-TW", "繁體中文"),
        LanguageOption("zh-CN", "简体中文"),
        LanguageOption("ja", "日本語"),
        LanguageOption("ko", "한국어"),
        LanguageOption("de", "Deutsch"),
        LanguageOption("fr", "Français"),
        LanguageOption("es", "Español"),
        LanguageOption("pt-BR", "Português (Brasil)"),
        LanguageOption("ru", "Русский"),
        LanguageOption("hi", "हिन्दी"),
        LanguageOption("id", "Bahasa Indonesia"),
        LanguageOption("vi", "Tiếng Việt"),
        LanguageOption("th", "ไทย"),
        LanguageOption("it", "Italiano"),
        LanguageOption("tr", "Türkçe"),
        LanguageOption("ar", "العربية")
    )

    fun normalizeTag(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals(TAG_SYSTEM, ignoreCase = true)) {
            return TAG_SYSTEM
        }
        val normalized = trimmed.replace('_', '-')
        val lower = normalized.lowercase()
        when {
            lower == "in" || lower.startsWith("in-") || lower == "id" || lower.startsWith("id-") -> return "id"
            lower == "zh-tw" || lower == "zh-hk" || lower == "zh-mo" || lower.startsWith("zh-hant") -> return "zh-TW"
            lower == "zh-cn" || lower == "zh-sg" || lower.startsWith("zh-hans") -> return "zh-CN"
            lower == "pt" || lower == "pt-br" -> return "pt-BR"
        }
        val exact = SUPPORTED.firstOrNull { it.tag.equals(normalized, ignoreCase = true) }
        if (exact != null) return exact.tag
        val langPrefix = lower.substringBefore('-')
        val byPrefix = SUPPORTED.firstOrNull { it.tag.equals(langPrefix, ignoreCase = true) }
        return byPrefix?.tag ?: TAG_SYSTEM
    }

    fun getSavedTag(context: Context): String {
        val sp = context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
        val stored = normalizeTag(sp.getString(PREF_KEY, TAG_SYSTEM))
        if (stored != TAG_SYSTEM) return stored
        // On Android 13+, reflect system per-app language if changed outside the app
        val appLocales = AppCompatDelegate.getApplicationLocales()
        if (!appLocales.isEmpty) {
            val activeTag = appLocales.get(0)?.toLanguageTag()
            val normalized = normalizeTag(activeTag)
            if (normalized != TAG_SYSTEM) return normalized
        }
        return TAG_SYSTEM
    }

    fun getDisplayLabel(context: Context, tag: String): String {
        val normalized = normalizeTag(tag)
        if (normalized == TAG_SYSTEM) {
            return context.getString(R.string.lang_system)
        }
        return SUPPORTED.firstOrNull { it.tag == normalized }?.nativeName
            ?: context.getString(R.string.lang_system)
    }

    fun getPickerEntries(context: Context): Pair<Array<String>, Array<String>> {
        val labels = ArrayList<String>(SUPPORTED.size + 1)
        val tags = ArrayList<String>(SUPPORTED.size + 1)
        labels.add(context.getString(R.string.lang_system))
        tags.add(TAG_SYSTEM)
        for (opt in SUPPORTED) {
            labels.add(opt.nativeName)
            tags.add(opt.tag)
        }
        return labels.toTypedArray() to tags.toTypedArray()
    }

    fun toLocaleList(tag: String): LocaleListCompat {
        val normalized = normalizeTag(tag)
        return if (normalized == TAG_SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(normalized)
        }
    }

    fun saveAndApply(context: Context, tag: String) {
        val normalized = normalizeTag(tag)
        context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_KEY, normalized)
            .apply()
        AppCompatDelegate.setApplicationLocales(toLocaleList(normalized))
    }

    fun applySavedLocale(context: Context) {
        val sp = context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
        val stored = normalizeTag(sp.getString(PREF_KEY, TAG_SYSTEM))
        if (stored != TAG_SYSTEM) {
            AppCompatDelegate.setApplicationLocales(toLocaleList(stored))
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }
}
