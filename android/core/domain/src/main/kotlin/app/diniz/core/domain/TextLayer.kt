package app.diniz.core.domain

import java.util.UUID

/** Le style d'un texte écrit par-dessus : l'italique des œuvres, la police de l'interface, ou un bandeau plein. */
enum class TextStyle(val key: String, val label: String) {
    TITRE("titre", tr("Titre")),
    SIMPLE("simple", tr("Simple")),
    BANDEAU("bandeau", tr("Bandeau")),
    ;

    companion object {
        fun of(key: String?): TextStyle = entries.firstOrNull { it.key == key } ?: TITRE
    }
}

/** La police d'un texte ; [AUTO] : celle du style (« Titre » : l'italique des œuvres, sinon celle de l'interface). */
enum class TextFont(val key: String, val label: String) {
    AUTO("", tr("Auto")),
    TITRE("titre", tr("Titre")),
    SIMPLE("simple", tr("Simple")),
    MACHINE("machine", tr("Machine")),
    AFFICHE("affiche", tr("Affiche")),
    MANUSCRIT("manuscrit", tr("Manuscrit")),
    ELEGANT("elegant", tr("Élégant")),
    ARRONDI("arrondi", tr("Arrondi")),
    ;

    companion object {
        fun of(key: String?): TextFont = entries.firstOrNull { it.key == key } ?: AUTO

        /** Les polices qu'on choisit (« Auto » n'est jamais proposée). */
        val choices: List<TextFont> get() = entries.filter { it != AUTO }
    }
}

/** L'alignement des lignes d'un texte. */
enum class TextAlign(val key: String) {
    CENTER("center"), LEFT("left"), RIGHT("right");

    companion object {
        fun of(key: String?): TextAlign = entries.firstOrNull { it.key == key } ?: CENTER
    }
}

/**
 * Un texte écrit par-dessus une photo, une vidéo ou un montage. Tout du long par défaut ; sinon de [start] à [end]
 * (secondes ; [end] à 0 : jusqu'au bout). Sur une vidéo ou un montage, le serveur l'incruste ; sur une photo, celui de
 * tout du long est incrusté et celui qui n'apparaît qu'un temps est dessiné par l'app pendant qu'on la regarde.
 * [x], [y] : centre, en proportion du cadre ; [size] : taille des lettres, en proportion de sa largeur.
 */
data class TextLayer(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val style: TextStyle = TextStyle.TITRE,
    val color: String = "#FFFFFF",
    val x: Double = 0.5,
    val y: Double = 0.5,
    val size: Double = 0.08,
    val rotation: Double = 0.0,
    val start: Double = 0.0,
    val end: Double = 0.0,
    val font: TextFont = TextFont.AUTO,
    val align: TextAlign = TextAlign.CENTER,
) {
    /** La police qui le dessine. */
    val fontKey: TextFont get() = if (font != TextFont.AUTO) font else if (style == TextStyle.TITRE) TextFont.TITRE else TextFont.SIMPLE

    /** Sur un fond plein (« Bandeau »). */
    val hasBackground: Boolean get() = style == TextStyle.BANDEAU

    val isLasting: Boolean get() = start == 0.0 && end == 0.0

    fun isVisible(time: Double): Boolean = time >= start && (end == 0.0 || time < end)
}

/**
 * Une seule vidéo, montée sur des pistes : la piste Vidéo (les prises, dans l'ordre), ce qui passe par-dessus, la piste
 * Texte et le son posé. Toujours vertical (9:16) ; une prise qui ne l'est pas est montrée entière. Sans prise : pas de
 * montage (un carrousel).
 */
data class Montage(
    val clips: List<Clip> = emptyList(),
    val layers: List<Layer> = emptyList(),
    val texts: List<TextLayer> = emptyList(),
    val soundStart: Double = 0.0,
    val soundVolume: Int = 100,
    /** Fondus du son posé, en secondes ; 0 : sans fondu. */
    val soundFadeIn: Double = 0.0,
    val soundFadeOut: Double = 0.0,
    /** Les pistes Son ; vide : le son du brouillon, réglé par `sound…`. */
    val sounds: List<Sound> = emptyList(),
    /** Le mixeur : les réglages de chaque piste Son, par numéro ; une piste absente : 100 %, entendue. */
    val lanes: List<SoundLane> = emptyList(),
    /** Le son des prises vidéo, tel que le mixeur le règle (sa ligne « Son de la vidéo ») : 100 %, entendu par défaut. */
    val clipLane: SoundLane = SoundLane(),
) {
    /** Un morceau de son posé : le passage d'un fichier ([offset], [length] ; 0 : jusqu'au bout), à [start]. */
    data class Sound(
        val id: String = UUID.randomUUID().toString(),
        /** L'envoi du son ; vide : un morceau de la bibliothèque libre ([trackId]) ou un son repris ([soundId]). */
        val uploadId: String = "",
        val trackId: String = "",
        val soundId: String = "",
        val start: Double,
        val offset: Double = 0.0,
        val length: Double = 0.0,
        val volume: Int = 100,
        val fadeIn: Double = 0.0,
        val fadeOut: Double = 0.0,
        /** La piste Son où il est posé : le mixeur règle chaque piste (volume, muet, baisse sous les autres). */
        val lane: Int = 0,
    )

    /** Une piste Son, telle que le mixeur la règle. « Seule » n'est qu'un réglage d'écoute : il n'est pas gardé. */
    data class SoundLane(
        /** Le volume de toute la piste, de 0 à 100, en plus de celui de chaque morceau. */
        val volume: Int = 100,
        /** Muette : on ne l'entend plus, ni à l'écoute ni à la sortie. */
        val muted: Boolean = false,
        /** Elle baisse d'elle-même quand une autre piste, ou le son des prises, se fait entendre (la musique sous la voix). */
        val ducked: Boolean = false,
    )

    /** Une prise de la piste Vidéo ; une même prise coupée en deux donne deux prises. */
    data class Clip(
        val id: String = UUID.randomUUID().toString(),
        val uploadId: String,
        val edit: MediaEdit = MediaEdit(),
        val photoDuration: Double = PHOTO_DURATION,
    )

    /** Une photo ou une vidéo posée par-dessus, de [start] à [end] ; centre et largeur en proportion du cadre. */
    data class Layer(
        val id: String = UUID.randomUUID().toString(),
        val uploadId: String,
        val edit: MediaEdit = MediaEdit(),
        val start: Double,
        val end: Double,
        val x: Double = 0.5,
        val y: Double = 0.3,
        val width: Double = 0.4,
        val rotation: Double = 0.0,
    )

    val isEmpty: Boolean get() = clips.isEmpty()

    companion object {
        /** Une photo dure trois secondes par défaut. */
        const val PHOTO_DURATION = 3.0

        /** Huit pistes Son au plus, comme le serveur. */
        const val SOUND_LANES = 8
    }
}
