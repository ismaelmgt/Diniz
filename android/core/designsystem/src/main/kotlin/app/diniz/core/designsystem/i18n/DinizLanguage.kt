package app.diniz.core.designsystem.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.icu.util.ULocale
import android.os.Build
import android.os.LocaleList
import app.diniz.core.designsystem.R
import app.diniz.core.domain.I18n
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * La langue de DINIZ. Par défaut celle du téléphone, si l'app la parle ; sinon le français (les ressources par défaut,
 * values/, sont en français). Paramètres → Langue : la liste des langues, la coche sur celle en cours ; un choix relance
 * l'app aussitôt dans cette langue.
 *
 * Les textes : `tr("…")` (core:domain) trouve ici la traduction de chaque gabarit français dans les ressources de la
 * langue (values-xx/diniz_strings.xml, générées par tools/i18n/android_i18n.py), sous le nom « t_ » + son empreinte.
 *
 * La traduction du contenu des gens (« Voir la traduction », à venir) ne suit pas l'interface : elle vise la langue
 * choisie ici si le traducteur la connaît, sinon celle du téléphone, même si l'interface n'existe pas dans celle-ci.
 */
object DinizLanguage {
    private const val PREFS = "diniz.language"
    private const val KEY = "tag"
    private val ids = ConcurrentHashMap<String, Int>()

    /** La langue des ressources à l'ouverture de l'app : si elle change en route (Réglages d'Android), on relance. */
    private var launchLocale: Locale? = null

    /** Branche `tr()` sur les ressources de l'activité (sa langue est celle de l'app). Rend false s'il faut relancer. */
    fun install(activity: Activity): Boolean {
        val locale = activity.resources.configuration.locales[0]
        val first = launchLocale ?: locale.also { launchLocale = it }
        if (first != locale) {
            restart(activity)
            return false
        }
        // Les dates et les nombres suivent l'interface : un téléphone dans une langue que DINIZ n'a pas affiche
        // l'interface en français, ses dates aussi.
        val app = current(activity)
        if (ULocale.forLocale(locale).language != ULocale.forLanguageTag(app).language) {
            Locale.setDefault(Locale.forLanguageTag(app))
        }
        val resources = activity.resources
        val pkg = activity.packageName
        ids.clear()
        I18n.strings = { template -> resourceId(resources, pkg, "string", template)?.let(resources::getString) }
        I18n.plurals = { template, count ->
            resourceId(resources, pkg, "plurals", template)?.let { resources.getQuantityString(it, count) }
        }
        return true
    }

    /** Les langues de l'app (codes BCP 47 : « fr », « pt-BR », « zh-Hans »). */
    fun available(context: Context): List<String> = context.resources.getStringArray(R.array.diniz_languages).toList()

    /** La langue de l'app en ce moment : celle choisie dans DINIZ, sinon celle du téléphone qu'elle parle, sinon le
     *  français. */
    fun current(context: Context): String {
        val available = available(context)
        chosen(context)?.let { tag -> match(Locale.forLanguageTag(tag), available)?.let { return it } }
        val device = context.resources.configuration.locales
        for (i in 0 until device.size()) match(device[i], available)?.let { return it }
        return "fr"
    }

    /** Le nom d'une langue, écrit dans cette langue (« Français », « Deutsch », « 日本語 »). */
    fun name(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        val name = locale.getDisplayName(locale)
        return name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    }

    /** Choisit la langue de DINIZ et relance l'app dans cette langue. */
    fun choose(activity: Activity, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            // Android garde lui-même la langue de chaque app (la même que Réglages → Applis → DINIZ → Langue).
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).commit()
        }
        restart(activity)
    }

    /** Avant Android 13 (qui le fait lui-même) : le contexte de l'activité dans la langue choisie, s'il y en a une. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocales(LocaleList(locale)) }
        return base.createConfigurationContext(config)
    }

    private fun chosen(context: Context): String? {
        if (Build.VERSION.SDK_INT >= 33) {
            val app = context.getSystemService(LocaleManager::class.java).applicationLocales
            return if (app.isEmpty) null else app[0].toLanguageTag()
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
    }

    /** La langue de l'app qui répond à une langue du téléphone (« pt » → pt-BR, « zh-TW » → zh-Hant), ou null. */
    private fun match(locale: Locale, available: List<String>): String? {
        val wanted = ULocale.addLikelySubtags(ULocale.forLocale(locale))
        val candidates = available.map { it to ULocale.addLikelySubtags(ULocale.forLanguageTag(it)) }
            .filter { (_, it) -> it.language == wanted.language && it.script == wanted.script }
        return candidates.firstOrNull { (_, it) -> it.country == wanted.country }?.first ?: candidates.firstOrNull()?.first
    }

    private fun resourceId(resources: Resources, pkg: String, type: String, template: String): Int? {
        val id = ids.getOrPut(type + template) {
            @Suppress("DiscouragedApi") // les noms sont calculés : t_ + empreinte du gabarit français
            resources.getIdentifier(resourceName(template), type, pkg)
        }
        return id.takeIf { it != 0 }
    }

    /** Le nom de la ressource d'un gabarit : « t_ » et les 12 premiers chiffres de son SHA-1 (comme l'outil). */
    fun resourceName(template: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(template.toByteArray(Charsets.UTF_8))
        return "t_" + digest.joinToString("") { "%02x".format(it) }.take(12)
    }

    private fun restart(activity: Activity) {
        val intent = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return
        activity.startActivity(intent)
        activity.finishAffinity()
        Runtime.getRuntime().exit(0)
    }
}
