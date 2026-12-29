package app.diniz.core.domain

/**
 * Les textes de l'app, écrits en français dans le code et traduits à l'affichage, comme sur iPhone :
 * `tr("Bon retour, %1\$s", nom)`, `trPlural("%1\$s œuvres", n, n)`.
 *
 * Le gabarit français est la clé. Au lancement, l'app branche ici la recherche de sa traduction dans les ressources
 * Android (une par langue, générées par tools/i18n/android_i18n.py). Sans traduction : le français. Ce module, sans
 * Android, peut ainsi écrire ses propres textes (libellés, messages d'erreur).
 */
object I18n {
    /** La traduction d'un gabarit dans la langue de l'app, ou null : le gabarit français reste. */
    @Volatile var strings: (String) -> String? = { null }

    /** La forme de pluriel d'un gabarit pour un nombre (« one », « few »… selon la langue), ou null. */
    @Volatile var plurals: (String, Int) -> String? = { _, _ -> null }
}

/** Le texte dans la langue de l'app, ses valeurs (%1$s, %2$s…) remplies. */
fun tr(template: String, vararg args: Any?): String {
    val text = I18n.strings(template) ?: template
    return if (args.isEmpty()) text else text.format(*args)
}

/**
 * Le texte d'un nombre dans la langue de l'app, avec sa forme de pluriel (« 0 followers », « 3 работы ») : jamais un
 * mot choisi par la règle française. `template` est la forme française du pluriel, `one` celle du singulier ; le nombre
 * y est %1$d, les autres valeurs %2$s, %3$s…
 */
fun trPlural(template: String, one: String, count: Int, vararg args: Any?): String {
    val text = I18n.plurals(template, count) ?: if (count <= 1) one else template
    return text.format(count, *args)
}
