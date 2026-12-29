package app.diniz.core.domain

enum class MediaKind { IMAGE, VIDEO }

/** Média d'une œuvre : son adresse et la couleur dominante extraite par le serveur (images). */
data class WorkMedia(
    val kind: MediaKind,
    val url: String,
    /** « #RRGGBB », vide si inconnue (vidéos). */
    val dominantColorHex: String,
    /** Couverture d'une vidéo (l'instant choisi à la publication) ; null : sa première image. */
    val posterUrl: String? = null,
    /** Dimensions en pixels, 0 si inconnues. */
    val width: Int = 0,
    val height: Int = 0,
    /** Photo : les textes qui n'apparaissent qu'un temps, que l'app dessine par-dessus pendant qu'on la regarde. */
    val texts: List<TextLayer> = emptyList(),
    /**
     * Versions plus légères, faites par le serveur après la publication (null tant qu'elles ne sont pas prêtes) :
     * économie (photo de 720 px, vidéo de 640 px de grand côté) et standard (photo de 1 080 px, vidéo de 854 px).
     */
    val ecoUrl: String? = null,
    val standardUrl: String? = null,
    /** Vidéo : le flux adaptatif (HLS), dont le lecteur choisit le palier selon le débit. */
    val streamUrl: String? = null,
)

/** Fichier choisi dans la galerie, prêt à être envoyé. */
class MediaUpload(
    val bytes: ByteArray,
    val filename: String,
    val mimeType: String,
    /** Son posé sur toute la publication (photos, carrousel), et non un média du carrousel. */
    val isSound: Boolean = false,
    /** Description de l'image pour les lecteurs d'écran (portée par le premier média de la publication). */
    val altText: String = "",
)
