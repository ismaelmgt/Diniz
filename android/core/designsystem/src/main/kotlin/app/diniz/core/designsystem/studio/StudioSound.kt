package app.diniz.core.designsystem.studio

import app.diniz.core.designsystem.component.DinizLayer
import app.diniz.core.designsystem.component.DinizLayerEffect
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.diniz.core.designsystem.i18n.DinizFixedLayout
import app.diniz.core.domain.trPlural
import app.diniz.core.domain.tr
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.diniz.core.designsystem.component.dismissKeyboardOnSwipeDown
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LibraryTrack
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Un passage joué en boucle sur des photos : une minute au plus. */
internal const val PASSAGE_SECONDS = 60.0

private fun clockSeconds(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

/** « Titre · licence », ou « Titre · Mon fichier ». */
internal fun soundLabel(title: String, license: String) = "$title · ${license.ifEmpty { tr("Mon fichier") }}"

/** Un passage joué en boucle ([length] secondes à partir de [start]), sans blanc entre deux tours. */
internal class LoopPlayer(context: Context) {
    private val player = ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    private var current: Triple<String, Double, Double>? = null
    var isPlaying by mutableStateOf(false)
        private set

    fun loop(url: String, start: Double, length: Double, autoplay: Boolean = true) {
        val key = Triple(url, start, length)
        if (key != current) {
            current = key
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs((start.coerceAtLeast(0.0) * 1000).toLong())
                .setEndPositionMs(((start.coerceAtLeast(0.0) + length.coerceAtLeast(0.5)) * 1000).toLong())
                .build()
            player.setMediaItem(MediaItem.Builder().setUri(url).setClippingConfiguration(clip).build())
            player.prepare()
        }
        if (autoplay) resume() else pause()
    }

    fun resume() {
        player.play()
        isPlaying = true
    }

    fun pause() {
        player.pause()
        isPlaying = false
    }

    fun toggle() = if (isPlaying) pause() else resume()

    fun stop() {
        pause()
        player.stop()
        player.clearMediaItems()
        current = null
    }

    fun release() = player.release()
}

@Composable
internal fun rememberLoopPlayer(): LoopPlayer {
    val context = LocalContext.current
    val loop = remember { LoopPlayer(context) }
    DisposableEffect(loop) { onDispose { loop.release() } }
    return loop
}

/** Par où la musique s'ouvre : la liste des morceaux, ou les pistes déjà posées. */
internal enum class MusicOpening { LIST, TRACKS }

/**
 * La musique posée sur une publication, pendant qu'on la façonne (photos ou texte) : le passage joué en boucle (ou les
 * pistes Son), sa pastille, et l'écran de la musique quand on l'ouvre. Une seule pièce pour la retouche des photos et
 * l'écriture d'un texte : ils se comportent pareil. Elle naît avec [rememberStudioMusic].
 */
internal class StudioMusic(val loop: LoopPlayer, val mix: MixPlayer) {
    /** La musique ouverte (liste des morceaux ou pistes) ; `null` : refermée. */
    var opening by mutableStateOf<MusicOpening?>(null)
    /** Mise en pause à la main : elle ne repart pas d'elle-même. */
    var pausedByHand by mutableStateOf(false)

    fun open(opening: MusicOpening) {
        loop.pause()
        mix.stop()
        this.opening = opening
    }

    /** La note : les pistes si elles existent, sinon la liste des morceaux. */
    fun openFromNote(session: StudioSession) = open(if (session.hasSoundMix) MusicOpening.TRACKS else MusicOpening.LIST)

    /** Les pistes Son jouent en boucle tant que la musique est refermée (sauf pause à la main) ; sinon le passage choisi. */
    fun play(session: StudioSession) {
        if (session.hasSoundMix) {
            loop.stop()
            if (opening == null && !pausedByHand) mix.play(session) else mix.stop()
            return
        }
        mix.stop()
        val sound = session.sound
        val playable = sound?.playableUrl
        if (opening != null || playable == null) {
            loop.stop()
            return
        }
        loop.loop(playable, session.draft.soundStart, passageLength(session.draft.soundStart, session.draft.soundLength, sound), autoplay = !pausedByHand)
    }
}

/**
 * Branche la musique d'une publication sur un écran : la boucle suit le morceau, s'arrête en quittant l'écran, et l'écran
 * de la musique s'ouvre par-dessus.
 */
@Composable
internal fun rememberStudioMusic(session: StudioSession): StudioMusic {
    val loop = rememberLoopPlayer()
    val mix = rememberMixPlayer()
    val music = remember(loop, mix) { StudioMusic(loop, mix) }
    val playable = session.sound?.playableUrl
    LaunchedEffect(session.hasSoundMix, playable, session.draft.soundStart, session.draft.soundLength, music.opening) { music.play(session) }
    DisposableEffect(music) { onDispose { loop.stop(); mix.stop() } }
    music.opening?.let { opening -> MusicScreen(session, opening) { music.opening = null } }
    return music
}

/** La pastille du son posé (rien s'il n'y en a pas) : ▶/⏸, modifier les pistes, changer de morceau, retirer. */
@Composable
internal fun StudioMusicPill(music: StudioMusic, session: StudioSession, modifier: Modifier = Modifier) {
    val sound = session.sound
    if (session.hasSoundMix) {
        val pending = session.sounds.mapNotNull { session.soundFiles[it.fileId] }.filter { it.trackId.isEmpty() }
            .map { if (it.uploadId.isEmpty()) 0f else session.center.uploads.progress(it.uploadId) ?: 1f }
        SoundPill(
            session.mixLabel, pending.minOrNull()?.takeIf { it < 1f }, music.mix.isPlaying, canPlay = true,
            onToggle = { music.mix.toggle(session); music.pausedByHand = !music.mix.isPlaying },
            choices = listOf(
                PillChoice(tr("Modifier les pistes")) { music.open(MusicOpening.TRACKS) },
                PillChoice(tr("Changer de morceau")) { music.open(MusicOpening.LIST) },
                PillChoice(tr("Retirer"), destructive = true) { music.mix.stop(); session.clearSoundMix(); session.scheduleSave() },
            ),
            modifier = modifier,
        )
    } else if (sound != null) {
        val progress = if (sound.trackId.isEmpty()) {
            (if (sound.uploadId.isEmpty()) 0f else session.center.uploads.progress(sound.uploadId))?.takeIf { it < 1f }
        } else {
            null
        }
        SoundPill(
            soundLabel(sound.name, sound.license), progress, music.loop.isPlaying, canPlay = sound.playableUrl != null,
            onToggle = { music.loop.toggle(); music.pausedByHand = !music.loop.isPlaying },
            choices = listOf(
                PillChoice(tr("Changer de morceau")) { music.open(MusicOpening.LIST) },
                PillChoice(tr("Retirer"), destructive = true) { music.loop.stop(); session.removeSound() },
            ),
            modifier = modifier,
        )
    }
}

/**
 * Le son du téléphone pendant qu'on écoute un montage ou ses pistes. On ne le prend qu'au moment où la lecture démarre, une
 * seule fois, et on le rend dès qu'elle s'arrête : la musique d'une autre app (une enceinte Bluetooth comprise) reprend
 * d'elle-même. Perdu (un appel, une autre app) ou la sortie qui change (casque, Bluetooth) : la lecture se met en pause, et
 * rien n'est redemandé avant la prochaine lecture. Jamais demandé dans la boucle de lecture.
 */
internal object StudioAudioFocus {
    private var request: AudioFocusRequest? = null
    private var manager: AudioManager? = null
    private var appContext: Context? = null
    private var noisy: BroadcastReceiver? = null
    private var devices: AudioDeviceCallback? = null
    /** Qui écoute en ce moment, et quoi faire si le son lui est repris. */
    private var owner: Any? = null
    private var onLost: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    fun begin(context: Context, who: Any, lost: () -> Unit) {
        if (owner === who) return
        // Une autre lecture de l'app avait le son : elle se met en pause.
        if (owner != null) interrupt()
        val app = context.applicationContext
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        owner = who
        onLost = lost
        appContext = app
        manager = audio
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener({ change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) interrupt()
            }, main)
            .build()
        request = focus
        audio.requestAudioFocus(focus)
        // Le casque qu'on débranche, l'enceinte qui se coupe.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) interrupt()
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(receiver, filter)
        noisy = receiver
        // Une sortie qui arrive ou s'en va (Bluetooth, casque). L'appel immédiat avec les sorties déjà là ne compte pas.
        var primed = false
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { if (primed && added.any { it.isSink }) interrupt() }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { if (primed && removed.any { it.isSink }) interrupt() }
        }
        audio.registerAudioDeviceCallback(callback, main)
        main.post { primed = true }
        devices = callback
    }

    /** La lecture de [who] s'arrête : le son est rendu. */
    fun end(who: Any) {
        if (owner !== who) return
        request?.let { manager?.abandonAudioFocusRequest(it) }
        noisy?.let { receiver -> runCatching { appContext?.unregisterReceiver(receiver) } }
        devices?.let { manager?.unregisterAudioDeviceCallback(it) }
        request = null
        noisy = null
        devices = null
        manager = null
        appContext = null
        owner = null
        onLost = null
    }

    private fun interrupt() {
        val lost = onLost
        owner?.let(::end)
        lost?.invoke()
    }
}

/**
 * Les pistes Son qu'on entend pendant la lecture : chaque morceau sous la tête de lecture joue au bon endroit de son
 * fichier, à son volume et avec ses fondus ; les autres se taisent. [start] prend le son du téléphone une fois, au début de
 * la lecture ; [stop] le rend. Le son d'une prise vidéo : sa seule piste audio, l'image n'est jamais décodée. Un lecteur ne
 * vit que le temps de son morceau (préparé un peu avant) : les décodeurs ne s'accumulent pas.
 */
internal class SoundDeck(private val context: Context) {
    private val players = mutableMapOf<String, Pair<String, ExoPlayer>>()
    /** Quand chaque morceau a été calé : un son qui démarre en retard (le réseau) n'est pas recalé en boucle. */
    private val seekedAt = mutableMapOf<String, Long>()
    /** La lecture a commencé et le son n'a pas été repris (appel, autre app, sortie changée). */
    private var listening = false

    /** La lecture démarre : le son du téléphone est pris ; [onInterrupted] : il a été repris, la lecture se met en pause. */
    fun start(onInterrupted: () -> Unit) {
        listening = true
        StudioAudioFocus.begin(context, this) {
            listening = false
            release()
            onInterrupted()
        }
    }

    /** [rates] : la vitesse d'un morceau (le son d'une prise ralentie ou accélérée) ; 1 par défaut. */
    fun sync(pieces: List<StudioSoundPiece>, files: Map<String, StudioSound>, at: Double, rates: Map<String, Double> = emptyMap()) {
        if (!listening) return
        val kept = mutableSetOf<String>()
        for (piece in pieces) {
            // Un morceau qui va commencer est préparé un peu avant, pour partir à l'heure.
            if (piece.volume <= 0 || at < piece.start - PREPARE || at >= piece.end) continue
            val url = files[piece.fileId]?.playableUrl ?: continue
            kept += piece.id
            val rate = rates[piece.id] ?: 1.0
            val player = players[piece.id]?.takeIf { it.first == url }?.second ?: ExoPlayer.Builder(context).build().also {
                players[piece.id]?.second?.release()
                // Le son d'une prise vidéo : seule sa piste son est lue, l'image n'est jamais décodée.
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                it.setMediaItem(MediaItem.fromUri(url))
                it.prepare()
                it.seekTo((piece.offset * 1000).toLong())
                it.setPlaybackSpeed(rate.toFloat())
                players[piece.id] = url to it
            }
            if (at < piece.start) continue
            val local = at - piece.start
            player.volume = (minOf(piece.volume / 100.0, 1.0) * fade(piece, local)).toFloat()
            val wanted = ((piece.offset + local * rate) * 1000).toLong()
            val settled = System.currentTimeMillis() - (seekedAt[piece.id] ?: 0L) > 1500
            if (!player.playWhenReady) {
                player.seekTo(wanted)
                player.setPlaybackSpeed(rate.toFloat())
                player.playWhenReady = true
                seekedAt[piece.id] = System.currentTimeMillis()
            } else if (settled && player.isPlaying && kotlin.math.abs(player.currentPosition - wanted) > 350) {
                player.seekTo(wanted)
                seekedAt[piece.id] = System.currentTimeMillis()
            }
        }
        // Ce qui n'est plus sous la tête de lecture (ni sur le point d'y passer) est libéré.
        players.keys.filter { it !in kept }.forEach { id ->
            players.remove(id)?.second?.release()
            seekedAt.remove(id)
        }
    }

    /** La tête de lecture saute ailleurs : les sons reprennent au nouvel endroit (le son du téléphone reste pris). */
    fun rewind() = release()

    /** La lecture s'arrête : tout se tait et le son du téléphone est rendu. */
    fun stop() {
        listening = false
        release()
        StudioAudioFocus.end(this)
    }

    private fun release() {
        players.values.forEach { it.second.release() }
        players.clear()
        seekedAt.clear()
    }

    private fun fade(piece: StudioSoundPiece, local: Double): Double {
        var level = 1.0
        if (piece.fadeIn > 0) level = minOf(level, local / piece.fadeIn)
        if (piece.fadeOut > 0) level = minOf(level, (piece.length - local) / piece.fadeOut)
        return level.coerceIn(0.0, 1.0)
    }

    private companion object {
        /** Combien de secondes avant son début un morceau est préparé. */
        const val PREPARE = 1.5
    }
}

/**
 * La vraie onde des fichiers son (règle du son 3) : le niveau le plus fort de chaque cinquantième de seconde, ramené au
 * plus fort du fichier (une onde lisible même pour un son enregistré bas). Lue hors du fil principal, une fois par
 * fichier ; seul un fichier sur le téléphone se lit (un son d'un brouillon rouvert est d'abord téléchargé).
 */
internal object StudioWaveforms {
    const val PER_SECOND = 50.0
    private val peaks = androidx.compose.runtime.mutableStateMapOf<String, FloatArray>()
    private val loading = mutableSetOf<String>()
    private val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    /** L'onde d'un fichier si elle est prête ; sinon elle se prépare, et ce qui la dessine se redessine quand elle l'est. */
    fun peaks(path: String): FloatArray? {
        peaks[path]?.let { return it }
        if (loading.add(path)) {
            scope.launch {
                val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { read(path) }.getOrNull() ?: FloatArray(0) }
                peaks[path] = read
                loading.remove(path)
                if (peaks.size > 40) peaks.keys.firstOrNull { it != path }?.let { peaks.remove(it) }
            }
        }
        return null
    }

    /** Le fichier décodé en PCM (MediaExtractor + MediaCodec, sans rien ajouter à l'app) et réduit à 50 valeurs par seconde. */
    private fun read(path: String): FloatArray {
        val extractor = android.media.MediaExtractor()
        var codec: android.media.MediaCodec? = null
        try {
            extractor.setDataSource(path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return FloatArray(0)
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val decoder = android.media.MediaCodec.createDecoderByType(format.getString(android.media.MediaFormat.KEY_MIME) ?: return FloatArray(0))
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            var rate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var isFloat = false
            var result = FloatArray(1024)
            var size = 0
            var current = 0f
            var count = 0
            val info = android.media.MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        val buffer = decoder.getInputBuffer(index) ?: continue
                        val read = extractor.readSampleData(buffer, 0)
                        if (read < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    out >= 0 -> {
                        idle = 0
                        val buffer = decoder.getOutputBuffer(out)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(java.nio.ByteOrder.nativeOrder())
                            val bucket = (rate / PER_SECOND).toInt().coerceAtLeast(1)
                            val samples = if (isFloat) info.size / 4 else info.size / 2
                            val floats = if (isFloat) buffer.asFloatBuffer() else null
                            val shorts = if (isFloat) null else buffer.asShortBuffer()
                            var k = 0
                            while (k + channels <= samples) {
                                // Une image : le plus fort de ses canaux.
                                for (c in 0 until channels) {
                                    val level = if (floats != null) abs(floats.get(k + c)) else abs(shorts!!.get(k + c).toInt()) / 32767f
                                    if (level > current) current = level
                                }
                                k += channels
                                count++
                                if (count == bucket) {
                                    if (size == result.size) result = result.copyOf(size * 2)
                                    result[size++] = current
                                    current = 0f
                                    count = 0
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(out, false)
                        if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                    out == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val changed = decoder.outputFormat
                        rate = changed.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                        channels = changed.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        isFloat = changed.containsKey(android.media.MediaFormat.KEY_PCM_ENCODING) &&
                            changed.getInteger(android.media.MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    }
                    // Un décodeur qui ne rend plus rien (fichier abîmé) : on garde ce qui a été lu.
                    inputDone && ++idle > 300 -> break
                }
            }
            val peaks = result.copyOf(size)
            val loudest = peaks.maxOrNull() ?: return peaks
            if (loudest <= 0f) return peaks
            for (i in peaks.indices) peaks[i] = (peaks[i] / loudest).coerceIn(0f, 1f)
            return peaks
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }
}

/** Les pistes Son seules jouées en boucle sur l'aperçu (la musique des photos), ou une fois (un morceau). */
internal class MixPlayer(context: Context, private val scope: CoroutineScope) {
    private val deck = SoundDeck(context)
    private var job: Job? = null
    var isPlaying by mutableStateOf(false)
        private set

    fun play(session: StudioSession, loops: Boolean = true) {
        stop()
        isPlaying = true
        job = scope.launch {
            deck.start { stop() }
            try {
                var time = 0.0
                var last = System.nanoTime()
                while (isActive) {
                    delay(50)
                    val now = System.nanoTime()
                    time += (now - last) / 1e9
                    last = now
                    if (time >= session.mixLength) {
                        if (!loops) break
                        time = 0.0
                    }
                    // Comme à la sortie : le mixeur règle chaque piste (volume, muette, baisse sous les autres).
                    deck.sync(session.audibleSounds(time, solo = null, clipsSpeak = false), session.soundFiles, time)
                }
            } finally {
                deck.stop()
                isPlaying = false
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        deck.stop()
        isPlaying = false
    }

    fun toggle(session: StudioSession, loops: Boolean = true) = if (isPlaying) stop() else play(session, loops)
}

@Composable
internal fun rememberMixPlayer(): MixPlayer {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mix = remember { MixPlayer(context, scope) }
    DisposableEffect(mix) { onDispose { mix.stop() } }
    return mix
}

/**
 * La musique d'une publication : la bibliothèque libre et mes fichiers ; un morceau choisi, on passe tout de suite à ses
 * pistes Son, où l'on en ajoute d'autres, coupe, décale, et règle la durée à la seconde près.
 */
@Composable
internal fun MusicScreen(session: StudioSession, opening: MusicOpening, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf(opening == MusicOpening.TRACKS && session.hasSoundMix) }
    var preparing by remember { mutableStateOf(false) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            preparing = true
            scope.launch {
                session.startSoundMix(uri)
                preparing = false
                if (session.hasSoundMix) tracks = true
            }
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // La musique d'une création : jamais refermée d'elle-même.
        DinizLayerEffect(DinizLayer.WORK, onClose)
        Box(
            // Un glissé vers le bas referme le clavier (un Dialog est une autre fenêtre : il faut le remettre ici).
            Modifier.fillMaxSize().background(StudioBlack).dismissKeyboardOnSwipeDown().statusBarsPadding().navigationBarsPadding().imePadding(),
        ) {
            if (tracks) {
                MontageStep(session, onBack = onClose, onNext = onClose, soundOnly = true)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioBar(tr("Annuler"), tr("Musique"), null, onLeading = onClose)
                    LibraryList(session.center, onFiles = { pickFile.launch("audio/*") }, onDinizSound = { card ->
                        session.startSoundMix(card.sound)
                        tracks = true
                    }) { track ->
                        session.startSoundMix(track)
                        tracks = true
                    }
                }
            }
            if (preparing) {
                BasicText(
                    tr("Préparation du son…"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White),
                    modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(14.dp)).padding(18.dp),
                )
            }
        }
    }
}

/** La bibliothèque libre posée sur une piste Son du montage : la liste seule, refermée dès qu'un morceau est choisi. */
@Composable
internal fun LibraryPickerDialog(
    center: PublicationCenter,
    onClose: () -> Unit,
    /** Un son repris sur DINIZ ; `null` : la bibliothèque libre seule. */
    onPickSound: ((app.diniz.core.domain.SoundCard) -> Unit)? = null,
    /** « Mes fichiers » à côté ; `null` : pas de fichiers. */
    onFiles: (() -> Unit)? = null,
    onPick: (LibraryTrack) -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Choisie pour une création : jamais refermée d'elle-même.
        DinizLayerEffect(DinizLayer.WORK, onClose)
        Column(
            Modifier.fillMaxSize().background(Color(0xFF141416)).dismissKeyboardOnSwipeDown().statusBarsPadding().navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioBar(tr("Fermer"), if (onPickSound == null) tr("Bibliothèque libre") else tr("Ajouter un son"), null, onLeading = onClose)
            LibraryList(center, onFiles = onFiles, onDinizSound = onPickSound, onPick = onPick)
        }
    }
}

/**
 * La bibliothèque libre : des morceaux du domaine public, en CC0 ou en CC BY (Openverse, Internet Archive), qu'on écoute
 * d'un toucher sur ▶ et qu'on choisit d'un toucher sur la ligne. Leur crédit s'affiche tout seul sur la publication.
 * [onFiles] : « Mes fichiers » à côté de la bibliothèque.
 */
@Composable
private fun LibraryList(
    center: PublicationCenter,
    onFiles: (() -> Unit)?,
    onDinizSound: ((app.diniz.core.domain.SoundCard) -> Unit)? = null,
    onPick: (LibraryTrack) -> Unit,
) {
    val context = LocalContext.current
    // Les sons de DINIZ d'abord, quand on les propose ; puis la bibliothèque libre.
    var diniz by remember { mutableStateOf(onDinizSound != null) }
    var query by remember { mutableStateOf("") }
    var mood by remember { mutableStateOf("") }
    var moods by remember { mutableStateOf(emptyList<String>()) }
    var tracks by remember { mutableStateOf(emptyList<LibraryTrack>()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(Unit) { moods = runCatching { center.repository.libraryMoods() }.getOrDefault(emptyList()) }
    LaunchedEffect(query, mood) {
        delay(250)
        loading = true
        try {
            tracks = center.repository.libraryTracks(query, mood)
            failure = null
        } catch (rejected: DinizFailure.Rejected) {
            failure = rejected.message
        } catch (_: Exception) {
            failure = tr("La bibliothèque n'est pas joignable pour l'instant.")
        }
        loading = false
    }
    fun toggle(track: LibraryTrack) {
        if (playing == track.id) {
            player.pause()
            playing = null
        } else {
            player.setMediaItem(MediaItem.fromUri(track.url))
            player.prepare()
            player.play()
            playing = track.id
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).height(40.dp).background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(rememberVectorPainter(Icons.Outlined.Search), null, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.6f)), modifier = Modifier.size(18.dp))
        BasicTextField(
            query, { query = it }, singleLine = true,
            textStyle = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White),
            cursorBrush = SolidColor(Color.White),
            decorationBox = { inner ->
                Box { if (query.isEmpty()) BasicText(tr("Chercher un son"), style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.4f))); inner() }
            },
            modifier = Modifier.weight(1f).semantics { contentDescription = tr("Chercher un son") },
        )
    }
    if (onFiles != null || onDinizSound != null) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onDinizSound != null) SourceChip(tr("Sons Diniz"), diniz) { player.pause(); playing = null; diniz = true }
            SourceChip(tr("Bibliothèque libre"), !diniz) { diniz = false }
            if (onFiles != null) SourceChip(tr("Mes fichiers"), false) { player.pause(); playing = null; onFiles() }
        }
    }
    if (diniz && onDinizSound != null) {
        DinizSounds(center, query, onDinizSound)
        return
    }
    if (moods.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg - 8.dp)) {
            moods.forEach { value ->
                val on = mood == value
                BasicText(
                    value, style = DinizTextStyles.ui(DinizFontSize.body, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.6f)),
                    modifier = Modifier.heightIn(min = 40.dp).clickable(role = Role.Button) { mood = if (on) "" else value }
                        .semantics { selected = on }.padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth()) {
        if (tracks.isEmpty()) {
            item {
                BasicText(
                    when {
                        loading -> tr("Recherche…")
                        failure != null -> failure!!
                        query.isEmpty() && mood.isEmpty() -> tr("La bibliothèque est encore vide.")
                        else -> tr("Aucun morceau ne correspond.")
                    },
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                )
            }
        }
        items(tracks, key = { it.id }) { track ->
            val isPlaying = playing == track.id
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clickable(role = Role.Button, onClickLabel = tr("Choisir ce morceau")) { player.pause(); playing = null; onPick(track) }
                    .padding(horizontal = DinizSpacing.lg, vertical = 6.dp)
                    .semantics { contentDescription = "${track.title}, ${track.artist}, ${track.licenseLabel}" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(40.dp).background(Color.White.copy(alpha = 0.12f), CircleShape)
                        .clickable(role = Role.Button, onClickLabel = if (isPlaying) tr("Arrêter l'écoute") else tr("Écouter")) { toggle(track) },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(rememberVectorPainter(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    BasicText(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
                    BasicText(
                        listOf(track.artist, if (track.duration > 0) clockSeconds(track.duration) else "", track.source).filter { it.isNotEmpty() }.joinToString(" · "),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
                    )
                }
                BasicText(
                    track.licenseLabel, maxLines = 1, style = DinizTextStyles.ui(DinizFontSize.label, FontWeight.SemiBold).copy(color = Color.White),
                    modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        if (tracks.isNotEmpty()) {
            item {
                BasicText(
                    tr("Domaine public, CC0 et CC BY, par Openverse et Internet Archive : le crédit du morceau s'affiche sur ta publication."),
                    style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.45f)),
                    modifier = Modifier.padding(DinizSpacing.lg),
                )
            }
        }
    }
}

/**
 * « Sons DINIZ » : les sons ouverts des autres (une voix, un bruit, un morceau publié seul) ; le crédit de leur auteur
 * s'affiche tout seul. Populaires, récents, ou ceux des comptes que je suis.
 */
@Composable
private fun DinizSounds(center: PublicationCenter, query: String, onPick: (app.diniz.core.domain.SoundCard) -> Unit) {
    val context = LocalContext.current
    var sort by remember { mutableStateOf(app.diniz.core.domain.SoundCard.Sort.POPULAR) }
    var cards by remember { mutableStateOf(emptyList<app.diniz.core.domain.SoundCard>()) }
    var loading by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(query, sort) {
        delay(250)
        loading = true
        cards = runCatching { center.repository.sounds(query, sort) }.getOrDefault(emptyList())
        loading = false
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = DinizSpacing.lg - 8.dp)) {
        app.diniz.core.domain.SoundCard.Sort.entries.forEach { value ->
            val on = sort == value
            BasicText(
                value.label, style = DinizTextStyles.ui(DinizFontSize.body, if (on) FontWeight.SemiBold else FontWeight.Normal).copy(color = Color.White.copy(alpha = if (on) 1f else 0.6f)),
                modifier = Modifier.heightIn(min = 40.dp).clickable(role = Role.Button) { sort = value }.semantics { selected = on }.padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }
    }
    LazyColumn(Modifier.fillMaxWidth()) {
        if (cards.isEmpty()) {
            item {
                BasicText(
                    when {
                        loading -> tr("Recherche…")
                        sort == app.diniz.core.domain.SoundCard.Sort.FOLLOWING -> tr("Les comptes que tu suis n'ont pas encore de son ouvert.")
                        else -> tr("Aucun son ne correspond.")
                    },
                    style = DinizTextStyles.ui(DinizFontSize.body).copy(color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center),
                    modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                )
            }
        }
        items(cards, key = { it.id }) { card ->
            val isPlaying = playing == card.id
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp)
                    .clickable(role = Role.Button, onClickLabel = tr("Choisir ce son")) { player.pause(); playing = null; onPick(card) }
                    .padding(horizontal = DinizSpacing.lg, vertical = 6.dp)
                    .semantics { contentDescription = tr("%1\$s, de @%2\$s", card.name, card.authorHandle) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // La pochette de l'œuvre d'origine, l'avatar de l'auteur dessus.
                Box(Modifier.size(48.dp)) {
                    coil3.compose.AsyncImage(card.coverUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.1f)))
                    coil3.compose.AsyncImage(
                        card.authorAvatarUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f)).border(2.dp, StudioBlack, CircleShape),
                    )
                }
                Column(Modifier.weight(1f)) {
                    BasicText(card.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = DinizTextStyles.ui(DinizFontSize.bodyLarge, FontWeight.SemiBold).copy(color = Color.White))
                    BasicText(
                        listOf(
                            "@${card.authorHandle}", if (card.isTrack) tr("morceau") else "", if (card.duration > 0) clockSeconds(card.duration) else "",
                            if (card.uses > 0) trPlural("%1\$d œuvres", "%1\$d œuvre", card.uses) else "",
                        ).filter { it.isNotEmpty() }.joinToString(" · "),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = Color.White.copy(alpha = 0.6f)),
                    )
                }
                Box(
                    Modifier.size(36.dp).background(Color.White.copy(alpha = 0.12f), CircleShape)
                        .clickable(role = Role.Button, onClickLabel = if (isPlaying) tr("Arrêter l'écoute") else tr("Écouter")) {
                            if (isPlaying) {
                                player.pause()
                                playing = null
                            } else {
                                val url = card.url ?: return@clickable
                                player.setMediaItem(MediaItem.fromUri(url))
                                player.prepare()
                                player.play()
                                playing = card.id
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Image(rememberVectorPainter(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** D'où vient le son : la bibliothèque libre, ou mes fichiers. */
@Composable
private fun SourceChip(title: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }, contentAlignment = Alignment.Center) {
        BasicText(
            title, style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = if (on) StudioBlack else Color.White),
            modifier = Modifier.background(if (on) Color.White else Color.White.copy(alpha = 0.12f), CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

/** Le fichier entier en barres ; la fenêtre blanche (la durée du morceau posé), c'est le passage qu'on fait glisser. */
@Composable
internal fun Band(length: Double, window: Double, chosen: Double, onChange: (Double) -> Unit, onRelease: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)
    val latest by rememberUpdatedState(chosen)
    val full = maxOf(length, 1.0)
    // Le temps va de gauche à droite dans toutes les langues : la bande ne se retourne pas.
    DinizFixedLayout {
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = DinizSpacing.lg).height(52.dp)
            .semantics { contentDescription = tr("Passage de %1\$s à %2\$s", clockSeconds(chosen), clockSeconds(chosen + window)) }
            .pointerInput(full, window) {
                var from = 0.0
                var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        from = latest
                        moved = 0f
                    },
                    onDragEnd = { release() },
                ) { c, amount ->
                    c.consume()
                    moved += amount
                    change((from + moved / size.width * full).coerceIn(0.0, maxOf(full - window, 0.0)).roundToInt().toDouble())
                }
            },
    ) {
        val width = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val step = 4.dp.toPx()
            var x = 0f
            var k = 0
            while (x < size.width) {
                val value = 0.3f + 0.7f * abs(sin(k * 0.55) * cos(k * 0.21)).toFloat()
                val h = size.height * value
                drawRoundRect(Color.White.copy(alpha = 0.35f), topLeft = Offset(x, (size.height - h) / 2), size = Size(2.dp.toPx(), h), cornerRadius = CornerRadius(1.dp.toPx()))
                x += step
                k++
            }
        }
        val windowWidth = (width * (window / full).toFloat()).coerceAtLeast(24.dp)
        Box(
            Modifier.offset(x = (width * (chosen / full).toFloat()).coerceAtMost(width - windowWidth)).width(windowWidth).height(52.dp)
                .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                .border(2.5.dp, Color.White, RoundedCornerShape(8.dp)),
        )
    }
    }
}

/** Ce qu'on peut faire du son posé, depuis sa pastille. */
/** Un choix du menu de la pastille son ; [destructive] : en rouge (« Retirer »), comme l'iPhone. */
internal data class PillChoice(val title: String, val destructive: Boolean = false, val onClick: () -> Unit)

/** Le son posé, en pastille sur l'aperçu : ▶/⏸ l'écoute ; le reste ouvre ce qu'on peut en faire. */
@Composable
internal fun SoundPill(
    label: String,
    progress: Float?,
    playing: Boolean,
    canPlay: Boolean,
    onToggle: () -> Unit,
    choices: List<PillChoice>,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val lift = with(LocalDensity.current) { 36.dp.roundToPx() }
    Box(modifier) {
        Row(Modifier.height(30.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp, 30.dp).then(
                    if (canPlay) Modifier.clickable(role = Role.Button, onClickLabel = if (playing) tr("Mettre la musique en pause") else tr("Écouter la musique"), onClick = onToggle) else Modifier,
                ),
                contentAlignment = Alignment.Center,
            ) {
                val icon = when {
                    !canPlay -> Icons.Outlined.MusicNote
                    playing -> Icons.Outlined.Pause
                    else -> Icons.Outlined.PlayArrow
                }
                Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(14.dp))
            }
            Row(
                Modifier.height(30.dp).widthIn(max = 230.dp).clickable(role = Role.Button, onClickLabel = tr("Changer la musique")) { menu = true }.padding(end = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText(
                    label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.caption, FontWeight.SemiBold).copy(color = Color.White), modifier = Modifier.weight(1f, fill = false),
                )
                if (progress != null) StudioRing(progress, 12)
            }
        }
        if (menu) {
            Popup(alignment = Alignment.BottomStart, offset = IntOffset(0, -lift), onDismissRequest = { menu = false }, properties = PopupProperties(focusable = true)) {
                Column(Modifier.width(230.dp).background(Color(0xFF1C1C1F), RoundedCornerShape(12.dp)).padding(vertical = 4.dp)) {
                    choices.forEach { choice ->
                        BasicText(
                            choice.title, style = DinizTextStyles.ui(DinizFontSize.body).copy(color = if (choice.destructive) Color(0xFFFF6B6B) else Color.White),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { menu = false; choice.onClick() }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

/** La note en haut de l'aperçu : elle ouvre la musique. */
@Composable
internal fun MusicNote(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(44.dp).clickable(role = Role.Button, onClickLabel = tr("Musique"), onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), contentAlignment = Alignment.Center) {
            Image(rememberVectorPainter(Icons.Outlined.MusicNote), tr("Musique"), colorFilter = ColorFilter.tint(Color.White), modifier = Modifier.size(18.dp))
        }
    }
}
