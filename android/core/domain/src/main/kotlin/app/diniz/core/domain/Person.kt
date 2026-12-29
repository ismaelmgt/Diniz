package app.diniz.core.domain

/** Quelqu'un : son identifiant, son nom, sa photo ([avatarUrl] ; null : les initiales). */
data class Person(val handle: String, val displayName: String, val avatarUrl: String? = null)
