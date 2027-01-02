package com.ksaetone.app

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.Locale

/** Languages offered inside Settings and synced with Android 13+ per-app language settings. */
enum class AppLanguage(val tag: String?, @param:StringRes val label: Int) {
    System(null, R.string.language_system),
    English("en", R.string.language_english),
    Khmer("km", R.string.language_khmer);

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            val normalized = tag?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT).orEmpty()
            return when {
                normalized == "en" || normalized.startsWith("en-") -> English
                normalized == "km" || normalized.startsWith("km-") -> Khmer
                else -> System
            }
        }

        fun fromSavedName(name: String?): AppLanguage =
            entries.find { it.name == name } ?: System
    }
}

private const val SETTINGS_PREFS = "tuner"
private const val LANGUAGE_KEY = "language"

/** Reads the active in-app language override, or [AppLanguage.System] when following the phone. */
fun currentAppLanguage(context: Context): AppLanguage {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
        return if (locales == null || locales.isEmpty) {
            AppLanguage.System
        } else {
            AppLanguage.fromTag(locales.get(0)?.toLanguageTag())
        }
    }
    val prefs = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
    return AppLanguage.fromSavedName(prefs.getString(LANGUAGE_KEY, null))
}

/**
 * Applies the saved language on Android 8–12 before the activity attaches its resources. Android
 * 13+ applies [LocaleManager.setApplicationLocales] automatically before `attachBaseContext`.
 */
fun wrapLanguageContext(base: Context): Context {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
    val prefs = base.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
    val tag = AppLanguage.fromSavedName(prefs.getString(LANGUAGE_KEY, null)).tag ?: return base
    val locale = Locale.forLanguageTag(tag)
    val config = Configuration(base.resources.configuration)
    config.setLocale(locale)
    config.setLocales(LocaleList(locale))
    return base.createConfigurationContext(config)
}

/** Changes the app language immediately, delegating to [LocaleManager] on Android 13+. */
fun applyAppLanguage(activity: Activity, language: AppLanguage) {
    if (currentAppLanguage(activity) == language) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val localeManager = activity.getSystemService(LocaleManager::class.java) ?: return
        val locales = if (language.tag == null) {
            LocaleList.getEmptyLocaleList()
        } else {
            LocaleList.forLanguageTags(language.tag)
        }
        localeManager.applicationLocales = locales
    } else {
        activity.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
            .edit(commit = true) { putString(LANGUAGE_KEY, language.name) }
        activity.recreate()
    }
}
