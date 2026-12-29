package app.diniz.core.domain

import java.time.Instant
import java.util.UUID

/** Le cadrage, en proportions (0…1) de l'image déjà tournée, retournée et redressée ; l'image entière par défaut. */
data class Crop(val x: Double = 0.0, val y: Double = 0.0, val w: Double = 1.0, val h: Double = 1.0) {
    val isFull: Boolean get() = x == 0.0 && y == 0.0 && w == 1.0 && h == 1.0
}

/** Ce que la retouche a décidé pour un média, sans jamais toucher à l'original : le serveur fabrique le rendu final. */
data class MediaEdit(
    val filter: String = "",
    val filterVersion: Int = 1,
    val intensity: Int = 100,
    /** Réglages nommés comme sur le serveur (exposure, contrast…) ; absent : 0. */
    val adjust: Map<String, Int> = emptyMap(),
    val crop: Crop = Crop(),
    val quarterTurns: Int = 0,
    val straighten: Double = 0.0,
    val mirror: Boolean = false,
    val trimStart: Double = 0.0,
    /** 0 : jusqu'au bout. */
    val trimEnd: Double = 0.0,
    val speed: Double = 1.0,
    val volume: Int = 100,
    /** Fondus du son d'une vidéo (et de l'image dans un montage), en secondes ; 0 : sans fondu. */
    val fadeIn: Double = 0.0,
    val fadeOut: Double = 0.0,
    val coverTime: Double = 0.0,
    /** Les textes écrits par-dessus. */
    val texts: List<TextLayer> = emptyList(),
    /**
     * Redresser une œuvre photographiée (photo seulement) : ses 4 coins dans l'image d'origine, en proportions (x, y),
     * haut-gauche, haut-droit, bas-droit, bas-gauche ; vide : rien.
     */
    val corners: List<Double> = emptyList(),
    /** Photo : neutraliser le reflet jaune d'un éclairage de salle. */
    val neutral: Boolean = false,
) {
    fun value(adjustment: Adjustment): Int = adjust[adjustment.key] ?: 0

    fun with(adjustment: Adjustment, value: Int): MediaEdit =
        copy(adjust = if (value == 0) adjust - adjustment.key else adjust + (adjustment.key to value))

    /** Les réglages touchés (un point sous chacun). */
    val touched: Set<Adjustment> get() = Adjustment.entries.filter { value(it) != 0 }.toSet()
}

/** Les quatorze réglages, dans l'ordre de l'écran. */
enum class Adjustment(val key: String, val label: String) {
    EXPOSURE("exposure", tr("Exposition")),
    BRIGHTNESS("brightness", tr("Luminosité")),
    CONTRAST("contrast", tr("Contraste")),
    HIGHLIGHTS("highlights", tr("Hautes lumières")),
    SHADOWS("shadows", tr("Ombres")),
    SATURATION("saturation", tr("Saturation")),
    VIBRANCE("vibrance", tr("Vibrance")),
    WARMTH("warmth", tr("Chaleur")),
    TINT("tint", tr("Teinte")),
    SHARPNESS("sharpness", tr("Netteté")),
    STRUCTURE("structure", tr("Structure")),
    GRAIN("grain", tr("Grain")),
    VIGNETTE("vignette", tr("Vignette")),
    FADE("fade", tr("Fondu"));

    /** Grain, vignette et fondu vont de 0 à 100 ; les autres de −100 à +100. */
    val isPositiveOnly: Boolean get() = this == GRAIN || this == VIGNETTE || this == FADE
}

/** Un filtre du catalogue du serveur : un jeu de réglages, et parfois le noir et blanc. */
data class FilterPreset(
    val name: String,
    val version: Int,
    val adjust: Map<String, Int>,
    val mono: Boolean,
    /** Sa famille (« Chauds », « Film »…) ; vide : sans famille. */
    val family: String = "",
)

/** Le format du carrousel : il vaut pour tous ses médias. */
enum class PublicationAspect(val key: String, val label: String, val ratio: Double?) {
    ORIGINAL("original", tr("Original"), null),
    SQUARE("1:1", "1:1", 1.0),
    PORTRAIT("4:5", "4:5", 4.0 / 5.0),
    STORY("9:16", "9:16", 9.0 / 16.0),
    LANDSCAPE("16:9", "16:9", 16.0 / 9.0);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: ORIGINAL
    }
}

/** Un morceau publié seul : l'habillage que l'app dessine autour de son son. */
enum class Habillage(val key: String, val label: String) {
    PLATINE("platine", "Tourne-disque"),
    MAGNETO("magneto", tr("Magnéto")),
    POCHETTE("pochette", tr("Pochette")),
    ONDE("onde", tr("Onde"));

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/** Où en est une publication. */
enum class DraftState(val key: String) {
    BROUILLON("brouillon"), PROGRAMME("programme"), EN_PUBLICATION("en_publication"), PUBLIE("publie"), ECHEC("echec");

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: BROUILLON
    }
}

/** Un média du brouillon : l'envoi de son original et ses retouches. */
data class DraftMediaRef(
    val uploadId: String,
    val edit: MediaEdit,
    val ready: Boolean = false,
    val url: String? = null,
    val kind: String = "",
)

/** Une publication en préparation, gardée sur le serveur : on la retrouve sur un autre appareil. */
data class PublicationDraft(
    val id: String = UUID.randomUUID().toString(),
    val state: DraftState = DraftState.BROUILLON,
    /** La version lue : l'enregistrement est refusé si un autre appareil l'a modifiée entre-temps. */
    val version: Int = 0,
    val text: String = "",
    val salon: ArtDomain? = null,
    val altText: String = "",
    val aspect: PublicationAspect = PublicationAspect.ORIGINAL,
    val media: List<DraftMediaRef> = emptyList(),
    val soundUploadId: String = "",
    /** Un morceau de la bibliothèque libre posé sur la publication ; vide : aucun. */
    val soundTrackId: String = "",
    /** Où commence le passage du son joué en boucle sur les photos, en secondes. */
    val soundStart: Double = 0.0,
    /** La durée de ce passage : 15, 30 ou 60 secondes. */
    val soundLength: Double = 60.0,
    /** Le nom de mon son, s'il est à moi ; vide : « Son original ». */
    val soundName: String = "",
    /** Mon son est ouvert à la reprise par les autres. */
    val soundOpen: Boolean = true,
    val habillage: Habillage? = null,
    val credits: List<CreditDraft> = emptyList(),
    val scheduledAt: Instant? = null,
    val failure: String = "",
    val contentId: String = "",
    val updatedAt: Instant = Instant.now(),
    /** Une suite dans l'infini : celle de mes œuvres qu'elle continue ; vide sinon. */
    val replyTo: String = "",
    /** Le projet d'un brouillon créé avant la fin de Collab : gardé tel que le serveur le rend ; vide sinon. */
    val projectId: String = "",
    /** Ma participation à ce duel (battles, version D) : anonyme jusqu'à la fin du vote ; vide sinon. */
    val battleId: String = "",
    /** Une seule vidéo montée sur des pistes ; sans prise : un carrousel. */
    val montage: Montage = Montage(),
    /** La forme « Un texte » : ses pages mises en forme (une ou plusieurs, un carrousel de pages), sans média. */
    val pages: List<TextPage> = emptyList(),
    /** « La remixer » : les autres pourront la reprendre dans une œuvre à eux (ouvert par défaut, comme l'iPhone). */
    val remixOpen: Boolean = true,
    /** « Ouverte aux battles » : avec un domaine, DINIZ pourra la mettre en duel dans l'arène (ouverte par défaut). */
    val battleOpen: Boolean = true,
    /** Un brouillon de remix : l'œuvre d'origine, dont le crédit partira avec la publication (le serveur le garde). */
    val remixOf: RemixOrigin? = null,
    /** Les sons envoyés des pistes Son et l'adresse où le serveur les garde (par envoi) : rouvert, le brouillon s'écoute. */
    val soundFileUrls: Map<String, String> = emptyMap(),
) {
    /** La première page ; `null` : ce n'est pas un texte. */
    val page: TextPage? get() = pages.firstOrNull()

    /** Remplace la première page en gardant les suivantes ; `null` : ce n'est plus un texte (toutes les pages partent). */
    fun withPage(page: TextPage?): PublicationDraft = copy(
        pages = when {
            page == null -> emptyList()
            pages.isEmpty() -> listOf(page)
            else -> listOf(page) + pages.drop(1)
        },
    )
}

/** Son nom dans les listes : une suite de l'infini, la première ligne de son texte, ou « Sans texte ». */
val PublicationDraft.displayTitle: String
    get() = when {
        replyTo.isNotEmpty() -> tr("Une suite")
        battleId.isNotEmpty() -> tr("Ma participation")
        text.isBlank() && page?.heading?.isNotBlank() == true -> page?.heading.orEmpty()
        text.isBlank() -> tr("Sans texte")
        else -> text.lineSequence().first()
    }

/** Un envoi par morceaux, vu par le serveur. */
data class UploadTicket(
    val id: String,
    val state: String,
    val received: Long,
    val size: Long,
    val chunkSize: Int,
    val mediaId: String,
    val failure: String,
) {
    val isReady: Boolean get() = state == "pret"
    val isFailed: Boolean get() = state == "echec"
}

/** Le brouillon a changé sur un autre appareil : il faut le recharger avant d'écrire. */
class DraftConflict : Exception(tr("Ce brouillon a changé sur un autre appareil."))

/** Le chemin d'une publication : brouillons, envoi des originaux par morceaux, publication sûre, programmation. */
/** Un morceau de la bibliothèque libre (domaine public, CC0 ou CC BY), avec son crédit. */
data class LibraryTrack(
    val id: String,
    val title: String,
    val artist: String,
    /** La licence en clair (« CC BY 4.0 », « Domaine public »). */
    val licenseLabel: String,
    /** Le crédit tel qu'il s'affichera sur l'œuvre. */
    val credit: String,
    /** En secondes ; 0 : inconnue. */
    val duration: Double,
    val genre: String,
    /** D'où il vient : « Openverse » ou « Internet Archive ». */
    val source: String,
    /** Le fichier, chez sa source (pour l'écouter). */
    val url: String,
)

interface PublicationRepository {
    suspend fun filters(): List<FilterPreset>
    /** La bibliothèque libre ; [query] cherche dans le titre et l'auteur, [mood] filtre par ambiance (vide : toutes). */
    suspend fun libraryTracks(query: String, mood: String): List<LibraryTrack>
    /** Les ambiances proposées dans la bibliothèque libre. */
    suspend fun libraryMoods(): List<String>
    /** Les sons ouverts à la reprise (« Sons DINIZ ») ; [query] cherche dans leur nom et l'identifiant de leur auteur. */
    suspend fun sounds(query: String, sort: SoundCard.Sort): List<SoundCard>
    /** La page d'un son : l'écouter, les œuvres qui le portent. */
    suspend fun sound(id: String): DinizSound
    /** Ouvrir ou fermer mon son à la reprise (pour la suite), le renommer (vide : inchangé). */
    suspend fun updateSound(id: String, isOpen: Boolean, name: String): DinizSound
    /** Signaler un son qui n'est pas à la personne qui l'a posté : il est coupé le temps de l'examen. */
    suspend fun reportSound(id: String, details: String)
    /** Mes Mentions (moi seul les vois). */
    suspend fun mentions(): Mentions
    suspend fun markMentionsSeen()
    /** Retirer mon nom d'une œuvre qui reprend mon son ou me crédite (elle reste en ligne). */
    suspend fun detachMention(kind: Mention.Kind, contentId: String)
    /** Confirmer ou refuser un crédit qu'on me propose sur une œuvre. */
    suspend fun answerCredit(id: String, accept: Boolean)
    suspend fun drafts(): List<PublicationDraft>
    suspend fun draft(id: String): PublicationDraft
    /** Remixer l'œuvre d'un autre (ouverte au remix) : un brouillon qui la reprend, son crédit déjà posé. */
    suspend fun startRemix(contentId: String): PublicationDraft
    /** Crée (version 0) ou enregistre ; [DraftConflict] si un autre appareil l'a modifié entre-temps. */
    suspend fun save(draft: PublicationDraft): PublicationDraft
    suspend fun delete(draftId: String)
    /** La même clé ne publie jamais deux fois. */
    suspend fun publish(draftId: String, key: String): PublicationDraft
    suspend fun schedule(draftId: String, at: Instant): PublicationDraft
    suspend fun unschedule(draftId: String): PublicationDraft
    suspend fun retry(draftId: String): PublicationDraft
    suspend fun startUpload(mime: String, size: Long, sha256: String): UploadTicket
    suspend fun uploadStatus(id: String): UploadTicket
    suspend fun sendChunk(uploadId: String, offset: Long, bytes: ByteArray): UploadTicket
    suspend fun completeUpload(id: String): UploadTicket
    /** Paramètres › Protection des œuvres : l'état du réglage (le bloc Protection de « Diffuser »). */
    suspend fun protection(): WorkProtection
    /** La protection d'une de mes œuvres publiées (l'écran « En ligne »). */
    suspend fun protection(contentId: String): ProtectedWork
    /** Mes duels en création dont l'œuvre n'est pas encore partie (« Ça t'attend »). */
    suspend fun waitingDuels(): List<Battle>
}
