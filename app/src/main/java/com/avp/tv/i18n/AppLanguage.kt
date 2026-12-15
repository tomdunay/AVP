package com.avp.tv.i18n

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.StringRes
import java.util.Locale

/**
 * In-app language choice (Settings > Language). English is the base language; the others are
 * picked per device and stored locally (not synced between TVs).
 *
 * Works the same on every Android version: the Application and Activity contexts are wrapped with
 * the chosen locale in attachBaseContext, and changing it recreates the Activity.
 */
object AppLanguage {

    /** [tag] is a BCP-47 language tag; "" means follow the device language. */
    data class Option(val tag: String, val nativeName: String)

    /** Native names are intentionally not translated, so people can always find their language. */
    val options = listOf(
        Option("", ""), // "System default" - label comes from resources
        Option("en", "English"),
        Option("fr", "Français"),
        Option("ro", "Română"),
        Option("hu", "Magyar"),
        Option("ru", "Русский"),
        Option("zh-CN", "简体中文"),
        Option("vi", "Tiếng Việt"),
    )

    private const val PREFS = "avp_language"
    private const val KEY_TAG = "tag"

    fun currentTag(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, "") ?: ""

    /** Returns a context whose resources use the chosen language (or the device language for system default). */
    fun wrap(base: Context): Context {
        val tag = currentTag(base)
        val locale = if (tag.isEmpty()) systemLocale() else Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /** Saves the choice and rebuilds the UI in the new language. */
    fun set(activity: Activity, tag: String) {
        if (tag == currentTag(activity)) return
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TAG, tag).apply()
        Strings.init(wrap(activity.applicationContext))
        activity.recreate()
    }

    private fun systemLocale(): Locale =
        android.content.res.Resources.getSystem().configuration.locales.get(0) ?: Locale.ENGLISH
}

/**
 * Global access to translated strings from anywhere (Compose, view models, repositories)
 * without passing a Context around. Initialised with a language-wrapped context.
 */
object Strings {
    @Volatile
    private var resources: android.content.res.Resources? = null

    fun init(localized: Context) {
        resources = localized.resources
    }

    fun get(@StringRes id: Int, vararg args: Any): String {
        val ctx = resources ?: error("Strings.init() not called")
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
    }
}

/** Shorthand: `str(R.string.settings)`, `str(R.string.last_synced_mins, mins)`. */
fun str(@StringRes id: Int, vararg args: Any): String = Strings.get(id, *args)
