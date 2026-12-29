package app.diniz.core.domain

import java.time.Instant

/** Le cachet du son que porte une œuvre (« ♪ Nom · @auteur ») : un son à quelqu'un, l'original ou une reprise. */
data class SoundStamp(
    val id: String,
    val name: String,
    /** Vide : l'auteur du son en a retiré son nom. */
    val authorHandle: String,
    /** Cette œuvre est celle où le son est né. */
    val isOriginal: Boolean,
    /** La pochette du son : l'image de son œuvre d'origine. */
    val coverUrl: String? = null,
) {
    /** « Nom · @auteur », ou le nom seul. */
    val label: String get() = if (authorHandle.isEmpty()) name else "$name · @$authorHandle"
}

/** La page d'un son : l'écouter, les œuvres qui le portent (l'originale d'abord), l'utiliser. */
data class DinizSound(
    val id: String,
    val name: String,
    val authorHandle: String,
    val authorName: String,
    val authorAvatarUrl: String?,
    val url: String?,
    val duration: Double,
    val isOpen: Boolean,
    val isMine: Boolean,
    val originId: String,
    val works: List<Work>,
    /** Combien d'œuvres le reprennent (l'originale non comprise). */
    val uses: Int = 0,
    val coverUrl: String? = null,
    /** Un morceau publié seul (pas un son posé sur des photos). */
    val isTrack: Boolean = false,
)

/** Un son ouvert à la reprise, dans la liste « Sons DINIZ ». */
data class SoundCard(
    val id: String,
    val name: String,
    val authorHandle: String,
    val authorAvatarUrl: String?,
    val url: String?,
    val duration: Double,
    val uses: Int,
    val coverUrl: String?,
    val isTrack: Boolean,
) {
    enum class Sort(val key: String, val label: String) {
        POPULAR("populaires", tr("Populaires")), RECENT("recents", tr("Récents")), FOLLOWING("abonnements", tr("Mes abonnements")),
    }

    /** Le son à reprendre, tel que l'atelier le pose. */
    val sound: DinizSound
        get() = DinizSound(
            id, name, authorHandle, authorHandle, authorAvatarUrl, url, duration, isOpen = true, isMine = false, originId = "",
            works = emptyList(), uses = uses, coverUrl = coverUrl, isTrack = isTrack,
        )
}

/** Une œuvre d'un autre qui me mentionne : elle reprend un de mes sons, me crédite, ou remixe une de mes œuvres. */
data class Mention(
    val id: String,
    val kind: Kind,
    val contentId: String,
    val title: String,
    val thumbnailUrl: String?,
    val byHandle: String,
    val byName: String,
    /** Le nom du son repris, ou le rôle crédité. */
    val detail: String,
    val soundId: String,
    val soundOpen: Boolean,
    /** Un crédit pas encore confirmé. */
    val pending: Boolean,
    val isNew: Boolean,
    val createdAt: Instant?,
) {
    enum class Kind(val key: String) { SOUND("son"), CREDIT("credit"), REMIX("remix") }
}

/** Mes Mentions (moi seul les vois), et combien sont arrivées depuis ma dernière visite. */
data class Mentions(val items: List<Mention>, val unseen: Int)
