package app.diniz.core.designsystem.studio

import app.diniz.core.domain.Montage
import app.diniz.core.domain.TextLayer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Les règles du montage (planche M4), sans Android : les mêmes que le rendu du serveur (media/montage.py) et que
 * l'iPhone. 30 images par seconde, les prises bout à bout, rien au-delà de la fin du film ; ce qui est posé (élément
 * par-dessus, texte) suit la prise sous son début. La session les applique ; les tests les vérifient seules.
 */
internal object MontageRules {
    /** Les images par seconde du montage, comme au rendu. */
    const val FPS = 30.0
    const val FRAME = 1.0 / FPS

    /** Ce que le serveur accepte : au-delà, le montage serait refusé à la publication. */
    const val MAX_CLIPS = 30
    const val MAX_LAYERS = 20
    const val MAX_TEXTS = 50
    const val MAX_SOUNDS = 40

    /** Un instant, calé sur l'image la plus proche. */
    fun onFrame(time: Double): Double = Math.round(time * FPS) / FPS

    /** Ce qui est posé sur le film : éléments par-dessus, textes, morceaux de son. */
    data class Placed(
        val layers: List<StudioLayer>,
        val texts: List<TextLayer>,
        val sounds: List<StudioSoundPiece>,
    )

    /** Le début de chaque prise, en secondes du montage. */
    fun starts(clips: List<StudioClip>, duration: (StudioClip) -> Double): List<Double> {
        var at = 0.0
        return clips.map { clip -> at.also { at += duration(clip) } }
    }

    /**
     * Après un changement des prises (déplacée, rognée, ralentie, ajoutée, retirée) : chaque élément et chaque texte
     * d'avant reprend sa place d'avant, puis suit la prise qui contenait son début (au-delà de la dernière prise : la
     * dernière). Il garde son décalage dans cette prise, borné à sa nouvelle durée moins une image ; sa durée ne change
     * pas ; un texte « jusqu'au bout » (fin 0) le reste. Si cette prise a été retirée, il reste où il était. Les sons ne
     * suivent pas les prises : ils reprennent leur place d'avant (un geste qui raccourcit puis rallonge le film ne les
     * laisse pas rognés). Ce qui est nouveau depuis l'état d'avant reste tel quel ; des prises inchangées ne décalent
     * rien. La règle 4 ([fit]) vient ensuite.
     */
    fun settle(
        beforeClips: List<StudioClip>,
        before: Placed,
        clips: List<StudioClip>,
        now: Placed,
        duration: (StudioClip) -> Double,
    ): Placed {
        val beforeStarts = starts(beforeClips, duration)
        val nowStarts = starts(clips, duration)
        val nowIndex = clips.withIndex().associate { (index, clip) -> clip.id to index }
        // Les prises n'ont pas changé : tout reprend sa place d'avant, sans rien décaler.
        val unchanged = beforeClips == clips

        /** Le nouveau début d'un élément qui commençait à [time] dans le montage d'avant. */
        fun follow(time: Double): Double {
            if (unchanged) return time
            beforeClips.forEachIndexed { index, clip ->
                val start = beforeStarts[index]
                if (time < start + duration(clip) || index == beforeClips.lastIndex) {
                    // La prise a disparu : l'élément reste où il était.
                    val at = nowIndex[clip.id] ?: return time
                    val offset = min(max(time - start, 0.0), max(duration(clips[at]) - FRAME, 0.0))
                    return nowStarts[at] + offset
                }
            }
            return time
        }

        val currentLayers = now.layers.associateBy { it.id }
        val beforeLayerIds = before.layers.mapTo(HashSet()) { it.id }
        val layers = before.layers.map { old ->
            val shift = follow(old.start) - old.start
            (currentLayers[old.id] ?: old).copy(start = old.start + shift, end = old.end + shift)
        } + now.layers.filter { it.id !in beforeLayerIds }

        val currentTexts = now.texts.associateBy { it.id }
        val beforeTextIds = before.texts.mapTo(HashSet()) { it.id }
        val texts = before.texts.map { old ->
            val shift = follow(old.start) - old.start
            val text = currentTexts[old.id] ?: old
            text.copy(start = old.start + shift, end = if (old.end > 0) old.end + shift else text.end)
        } + now.texts.filter { it.id !in beforeTextIds }

        val currentSounds = now.sounds.associateBy { it.id }
        val beforeSoundIds = before.sounds.mapTo(HashSet()) { it.id }
        val sounds = before.sounds.map { old ->
            (currentSounds[old.id] ?: old).copy(start = old.start, offset = old.offset, length = old.length)
        } + now.sounds.filter { it.id !in beforeSoundIds }

        return Placed(layers, texts, sounds)
    }

    /**
     * Rien ne dépasse le film, et tout tombe sur une image : ce qui finit après la fin du film est rogné à cette fin, ce
     * qui commence à moins d'une demi-image de la fin (ou après) est retiré. Un texte « jusqu'au bout » (fin 0) garde sa
     * fin à 0.
     */
    fun fit(film: Double, placed: Placed): Placed {
        val total = onFrame(film)
        val layers = placed.layers.mapNotNull { old ->
            val start = onFrame(max(old.start, 0.0))
            val end = onFrame(min(old.end, total))
            if (start < total - FRAME / 2 && end > start) old.copy(start = start, end = end) else null
        }
        val texts = placed.texts.mapNotNull { old ->
            val start = onFrame(max(old.start, 0.0))
            val end = if (old.end > 0) onFrame(min(old.end, total)) else 0.0
            if (start < total - FRAME / 2 && (old.end <= 0 || end > start)) old.copy(start = start, end = end) else null
        }
        val sounds = placed.sounds.mapNotNull { old ->
            val start = onFrame(max(old.start, 0.0))
            val length = onFrame(min(old.length, total - start))
            if (start < total - FRAME / 2 && length > 0) old.copy(start = start, length = length) else null
        }
        return Placed(layers, texts, sounds)
    }

    /**
     * Le son des prises vidéo, comme au rendu (règle 9) : un morceau par prise dont le son compte ([hasSound] : une vidéo
     * au volume au-dessus de 0), à sa place dans le film ; dans le fichier, il commence à `trimStart` et dure le temps de
     * la prise ; avec son volume et ses fondus. Son identifiant est celui de la prise, son fichier celui du média.
     */
    fun clipSounds(clips: List<StudioClip>, duration: (StudioClip) -> Double, hasSound: (StudioClip) -> Boolean): List<StudioSoundPiece> {
        val at = starts(clips, duration)
        return clips.withIndex().filter { (_, clip) -> hasSound(clip) && clip.edit.volume > 0 }.map { (index, clip) ->
            StudioSoundPiece(
                id = clip.id, fileId = clip.itemKey, start = at[index], offset = clip.edit.trimStart, length = duration(clip),
                volume = clip.edit.volume, fadeIn = clip.edit.fadeIn, fadeOut = clip.edit.fadeOut,
            )
        }
    }

    /**
     * Les repères de l'aimantation, pris dans l'état du début du geste : la tête de lecture, 0, la fin du film, les débuts
     * des prises, les bords des éléments, textes et sons. Jamais les bords de ce qu'on tire ([draggedId]). Pour une prise,
     * seuls les repères qui ne bougent pas avec elle : ni son début ni celui de la suivante (elle s'aimanterait à
     * elle-même), ni la fin du film, ni ce qui vient après elle (cela suit son bord et fuirait sous le doigt).
     */
    fun marks(
        playhead: Double,
        clips: List<StudioClip>,
        duration: (StudioClip) -> Double,
        placed: Placed,
        draggedId: String?,
    ): List<Double> {
        val at = starts(clips, duration)
        val own = clips.indexOfFirst { it.id == draggedId }
        val marks = mutableListOf(playhead, 0.0)
        val layers = placed.layers.filter { it.id != draggedId }
        val texts = placed.texts.filter { it.id != draggedId }
        val sounds = placed.sounds.filter { it.id != draggedId }
        if (own < 0) {
            marks += if (clips.isEmpty()) 0.0 else at.last() + duration(clips.last())
            marks += at
            marks += layers.flatMap { listOf(it.start, it.end) }
            marks += texts.flatMap { listOf(it.start, it.end) }.filter { it > 0 }
        } else {
            val limit = at[own] + duration(clips[own])
            marks += at.take(own)
            marks += layers.filter { it.start < limit }.flatMap { listOf(it.start, it.end) }
            marks += texts.filter { it.start < limit }.flatMap { listOf(it.start, it.end) }.filter { it > 0 }
        }
        marks += sounds.flatMap { listOf(it.start, it.end) }
        return marks
    }

    // ─── Les pistes Son et le mixeur (règles S4), comme l'iPhone et le rendu du serveur ───

    /** Les réglages d'une piste ; une piste que le mixeur n'a pas touchée : 100 %, entendue, ne baisse pas. */
    fun lane(lanes: List<Montage.SoundLane>, index: Int): Montage.SoundLane = lanes.getOrNull(index) ?: Montage.SoundLane()

    /**
     * La première piste où un morceau de [start] à [end] tient sans en chevaucher un autre ([ignoring] : le morceau qu'on
     * déplace) ; la dernière sinon.
     */
    fun freeLane(sounds: List<StudioSoundPiece>, start: Double, end: Double, ignoring: String? = null): Int {
        for (lane in 0 until Montage.SOUND_LANES) {
            val busy = sounds.any { it.lane == lane && it.id != ignoring && it.start < end && start < it.end }
            if (!busy) return lane
        }
        return Montage.SOUND_LANES - 1
    }

    /**
     * Ce qu'on entend à [time], comme à la sortie : chaque morceau au volume de sa piste (il s'ajoute au sien) ; une piste
     * muette se tait ; [solo] (« Seule », écoute seulement) fait taire les autres ; une piste qui baisse sous les autres
     * descend au quart dès qu'une autre piste, ou le son des prises ([clipsSpeak]), se fait entendre à cet instant.
     */
    fun audible(
        sounds: List<StudioSoundPiece>,
        lanes: List<Montage.SoundLane>,
        time: Double,
        solo: Int?,
        clipsSpeak: Boolean,
    ): List<StudioSoundPiece> {
        val playing = sounds.filter { it.volume > 0 && time >= it.start && time < it.end && !lane(lanes, it.lane).muted }
        val voices = clipsSpeak || playing.any { !lane(lanes, it.lane).ducked }
        return sounds.map { piece ->
            val settings = lane(lanes, piece.lane)
            var level = piece.volume.toDouble() * settings.volume / 100
            if (settings.muted || (solo != null && solo != piece.lane)) level = 0.0
            if (settings.ducked && voices) level *= 0.25
            piece.copy(volume = Math.round(level).toInt())
        }
    }

    /**
     * Deux morceaux d'une même piste qui se chevauchent se fondent l'un dans l'autre (fondu croisé, règle 7) : celui qui
     * entre a un fondu d'entrée d'au moins le chevauchement, celui qui sort un fondu de sortie d'au moins autant. Le
     * croisement ne fait qu'allonger les fondus choisis à la main ; séparés, ils y reviennent. Un fondu ne dépasse jamais
     * la moitié de son morceau ni dix secondes, et tombe sur une image. Un morceau dont rien ne change reste tel quel.
     */
    fun settleFades(sounds: List<StudioSoundPiece>): List<StudioSoundPiece> = sounds.map { piece ->
        var fadeIn = piece.chosenFadeIn ?: piece.fadeIn
        var fadeOut = piece.chosenFadeOut ?: piece.fadeOut
        for (other in sounds) {
            if (other.id == piece.id || other.lane != piece.lane) continue
            if (other.start < piece.start && other.end > piece.start) fadeIn = max(fadeIn, min(other.end, piece.end) - piece.start)
            if (other.start > piece.start && other.start < piece.end) fadeOut = max(fadeOut, piece.end - other.start)
        }
        val half = piece.length / 2
        val heardIn = onFrame(minOf(fadeIn, half, MAX_FADE))
        val heardOut = onFrame(minOf(fadeOut, half, MAX_FADE))
        if (heardIn == piece.fadeIn && heardOut == piece.fadeOut) {
            piece
        } else {
            // Les fondus choisis gardés tels qu'avant le croisement (ceux qu'il avait, s'ils n'étaient pas encore notés).
            piece.copy(
                fadeIn = heardIn, fadeOut = heardOut,
                chosenFadeIn = piece.chosenFadeIn ?: piece.fadeIn, chosenFadeOut = piece.chosenFadeOut ?: piece.fadeOut,
            )
        }
    }

    /** La clé « Seule » de la ligne « Son de la vidéo » du mixeur (les pistes Son ont les numéros 0 à 7). */
    const val VIDEO_LANE = -1

    /**
     * Ce qu'on entend du montage à [time], comme à la sortie : les pistes Son passées au mixeur ([audible]), et le son des
     * prises ([clipPieces]) passé par sa ligne [clipLane] : à son volume ; muet, ou si une autre ligne est « Seule », il se
     * tait ; « Baisse », il descend au quart dès qu'une piste Son non muette, qui ne baisse pas elle-même, joue (et il ne
     * fait alors plus baisser les pistes Son). [solo] = [VIDEO_LANE] fait taire toutes les pistes Son.
     */
    fun heardMontage(
        sounds: List<StudioSoundPiece>,
        lanes: List<Montage.SoundLane>,
        clipLane: Montage.SoundLane,
        clipPieces: List<StudioSoundPiece>,
        time: Double,
        solo: Int?,
    ): List<StudioSoundPiece> {
        val tracksSpeak = sounds.any { piece ->
            val settings = lane(lanes, piece.lane)
            piece.volume > 0 && time >= piece.start && time < piece.end && !settings.muted && !settings.ducked &&
                (solo == null || solo == piece.lane)
        }
        var factor = if (clipLane.muted || (solo != null && solo != VIDEO_LANE)) 0.0 else clipLane.volume / 100.0
        if (clipLane.ducked && tracksSpeak) factor *= 0.25
        val pieces = clipPieces.map { it.copy(volume = Math.round(it.volume * factor).toInt()) }
        val clipsSpeak = !clipLane.ducked && pieces.any { time >= it.start && time < it.end && it.volume > 0 }
        return audible(sounds, lanes, time, solo, clipsSpeak) + pieces
    }

    /** Un fondu dure dix secondes au plus. */
    const val MAX_FADE = 10.0

    /**
     * Le plus long fondu croisé permis entre deux morceaux voisins d'une piste : 10 s, et jamais plus de la moitié de l'un
     * ou de l'autre. Ainsi une piste ne joue jamais plus de deux morceaux à la fois.
     */
    fun crossfadeLimit(a: StudioSoundPiece, b: StudioSoundPiece): Double = minOf(MAX_FADE, a.length / 2, b.length / 2)

    /** Un morceau tient sur la piste [lane] s'il n'y chevauche ses voisins que d'un fondu croisé permis (règle du son). */
    fun fits(sounds: List<StudioSoundPiece>, piece: StudioSoundPiece, lane: Int): Boolean = sounds.all { other ->
        if (other.id == piece.id || other.lane != lane) return@all true
        val overlap = min(piece.end, other.end) - max(piece.start, other.start)
        overlap <= crossfadeLimit(piece, other) + 0.001
    }

    /**
     * Une piste joue un morceau à la fois, deux le temps d'un fondu croisé, jamais plus : un morceau posé ou glissé sur
     * d'autres va sur la piste la plus proche où il tient ; s'il n'en reste aucune, il se cale juste après son voisin, en
     * fondu croisé. [moved] : le morceau qu'on vient de bouger, c'est lui qui cède la place (sinon, celui qui commence après).
     */
    fun settleLanes(sounds: List<StudioSoundPiece>, moved: String? = null): List<StudioSoundPiece> {
        val result = sounds.toMutableList()
        repeat(result.size * 2 + 1) {
            val (kept, other) = firstClash(result, moved) ?: return result
            val index = result.indexOfFirst { it.id == other }
            val anchor = result.firstOrNull { it.id == kept } ?: return result
            if (index < 0) return result
            val piece = result[index]
            val lanes = (0 until Montage.SOUND_LANES).filter { it != piece.lane }.sortedBy { abs(it - piece.lane) }
            val lane = lanes.firstOrNull { fits(result, piece, it) }
            result[index] = if (lane != null) {
                piece.copy(lane = lane)
            } else {
                piece.copy(start = onFrame(max(anchor.end - crossfadeLimit(anchor, piece), anchor.start)))
            }
        }
        return result
    }

    /** Le premier chevauchement de trop sur une piste : (le morceau qui reste, celui qui doit céder). */
    private fun firstClash(sounds: List<StudioSoundPiece>, moved: String?): Pair<String, String>? {
        for (lane in 0 until Montage.SOUND_LANES) {
            val row = sounds.filter { it.lane == lane }.sortedWith(compareBy({ it.start }, { it.end }))
            for (i in row.indices) {
                val a = row[i]
                for (b in row.drop(i + 1)) {
                    if (b.start >= a.end) continue
                    val overlap = min(a.end, b.end) - b.start
                    if (overlap <= crossfadeLimit(a, b) + 0.001) continue
                    return if (b.id == moved || a.id != moved) a.id to b.id else b.id to a.id
                }
            }
        }
        return null
    }

    /**
     * Jusqu'où l'on peut tirer les bords d'un morceau sans couvrir ses voisins de piste plus que d'un fondu croisé : le
     * début le plus tôt et la fin la plus tardive (le rognage s'y arrête au lieu de faire sauter le morceau de piste).
     */
    fun edgeBounds(sounds: List<StudioSoundPiece>, piece: StudioSoundPiece): Pair<Double, Double> {
        var earliest = 0.0
        var latest = Double.POSITIVE_INFINITY
        for (other in sounds) {
            if (other.id == piece.id || other.lane != piece.lane) continue
            if (other.start < piece.start) {
                earliest = maxOf(earliest, other.end - min(MAX_FADE, other.length / 2), 2 * other.end - piece.end)
            } else {
                latest = minOf(latest, other.start + min(MAX_FADE, other.length / 2), 2 * other.start - piece.start)
            }
        }
        return earliest to latest
    }

    /**
     * Un brouillon d'avant le mixeur : tous ses morceaux sur la piste 1, même ceux qui se chevauchent. Ils sont rangés une
     * fois, par ordre de début, sur la première piste libre (un morceau qui commence quand l'autre finit la partage), pour
     * qu'un chevauchement ne devienne pas un fondu croisé. Au-delà de huit pistes : la dernière.
     */
    fun arrangeLanes(sounds: List<StudioSoundPiece>): List<StudioSoundPiece> {
        val lanes = IntArray(sounds.size)
        val ends = mutableListOf<Double>()
        for (index in sounds.indices.sortedBy { sounds[it].start }) {
            val piece = sounds[index]
            val free = ends.indexOfFirst { it <= piece.start + 0.01 }
            if (free in 0 until Montage.SOUND_LANES) {
                lanes[index] = free
                ends[free] = piece.end
            } else {
                lanes[index] = min(ends.size, Montage.SOUND_LANES - 1)
                ends.add(piece.end)
            }
        }
        return sounds.mapIndexed { index, piece -> piece.copy(lane = lanes[index]) }
    }

    /** Le repère le plus proche de [time], s'il est à portée ; sinon `null`. */
    fun nearest(time: Double, marks: List<Double>, reach: Double): Double? =
        marks.minByOrNull { abs(it - time) }?.takeIf { abs(it - time) < reach }

    /** La portée de l'aimantation : 3 images, ou 8 dp à l'écran si c'est plus large ([pps] : dp par seconde). */
    fun reach(pps: Float): Double = max(8.0 / pps, 3 * FRAME)
}
