package app.diniz.core.designsystem.studio

import app.diniz.core.domain.MediaEdit
import app.diniz.core.domain.Montage
import app.diniz.core.domain.TextLayer
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Les règles du montage (planche M4), sans Android : ce qui est posé suit sa prise, rien ne dépasse le film. */
class MontageRulesTest {
    private val frame = MontageRules.FRAME

    /** Des prises photo : leur durée est celle choisie. */
    private fun photo(seconds: Double, id: String = "c$seconds") = StudioClip(id = id, itemKey = "i-$id", edit = MediaEdit(), photoDuration = seconds)
    private val duration: (StudioClip) -> Double = { it.photoDuration }
    private fun layer(start: Double, end: Double, id: String = "l$start") = StudioLayer(id = id, itemKey = "x", start = start, end = end)
    private fun text(start: Double, end: Double, id: String = "t$start") = TextLayer(id = id, text = "a", start = start, end = end)
    private fun sound(start: Double, length: Double, id: String = "s$start") = StudioSoundPiece(id = id, fileId = "f", start = start, length = length)
    private fun placed(layers: List<StudioLayer> = emptyList(), texts: List<TextLayer> = emptyList(), sounds: List<StudioSoundPiece> = emptyList()) =
        MontageRules.Placed(layers, texts, sounds)

    private fun near(expected: Double, actual: Double) = assertTrue(abs(expected - actual) < 1e-9, "attendu $expected, obtenu $actual")

    @Test
    fun `un instant tombe sur l'image la plus proche`() {
        near(1.0, MontageRules.onFrame(1.01))
        near(1.0 + frame, MontageRules.onFrame(1.02))
        near(0.0, MontageRules.onFrame(0.0))
    }

    @Test
    fun `un element suit sa prise quand celle d'avant raccourcit, en gardant sa duree`() {
        val a = photo(4.0, "a")
        val b = photo(3.0, "b")
        val before = placed(layers = listOf(layer(5.0, 6.5)))
        val after = MontageRules.settle(listOf(a, b), before, listOf(a.copy(photoDuration = 2.0), b), before, duration)
        near(3.0, after.layers.single().start)
        near(4.5, after.layers.single().end)
    }

    @Test
    fun `un element suit sa prise deplacee`() {
        val a = photo(2.0, "a")
        val b = photo(3.0, "b")
        // Dans b, une seconde après son début.
        val before = placed(texts = listOf(text(3.0, 4.0)))
        val after = MontageRules.settle(listOf(a, b), before, listOf(b, a), before, duration)
        near(1.0, after.texts.single().start)
        near(2.0, after.texts.single().end)
    }

    @Test
    fun `le decalage est borne a la nouvelle duree de la prise moins une image`() {
        val a = photo(4.0, "a")
        val before = placed(layers = listOf(layer(3.5, 4.0)))
        val after = MontageRules.settle(listOf(a), before, listOf(a.copy(photoDuration = 2.0)), before, duration)
        near(2.0 - frame, after.layers.single().start)
        near(2.0 - frame + 0.5, after.layers.single().end)
    }

    @Test
    fun `au-dela de la derniere prise, un element suit la derniere`() {
        val a = photo(2.0, "a")
        val b = photo(2.0, "b")
        val before = placed(layers = listOf(layer(5.0, 6.0)))
        val after = MontageRules.settle(listOf(a, b), before, listOf(a.copy(photoDuration = 1.0), b), before, duration)
        // Décalage de 3 s dans b, borné à 2 s moins une image ; b commence maintenant à 1 s.
        near(1.0 + 2.0 - frame, after.layers.single().start)
    }

    @Test
    fun `si sa prise est retiree, l'element reste ou il etait`() {
        val a = photo(2.0, "a")
        val b = photo(3.0, "b")
        val before = placed(layers = listOf(layer(3.0, 4.0)))
        val after = MontageRules.settle(listOf(a, b), before, listOf(a), before, duration)
        near(3.0, after.layers.single().start)
        // Puis rien ne dépasse le film : il commence après la fin, il est retiré.
        assertTrue(MontageRules.fit(2.0, after).layers.isEmpty())
    }

    @Test
    fun `un texte jusqu'au bout garde sa fin a 0`() {
        val a = photo(2.0, "a")
        val b = photo(3.0, "b")
        val before = placed(texts = listOf(text(2.5, 0.0)))
        val after = MontageRules.settle(listOf(a, b), before, listOf(a.copy(photoDuration = 1.0), b), before, duration)
        near(1.5, after.texts.single().start)
        assertEquals(0.0, after.texts.single().end)
        assertEquals(0.0, MontageRules.fit(4.0, after).texts.single().end)
    }

    @Test
    fun `ce qui est nouveau depuis l'etat d'avant reste tel quel`() {
        val a = photo(2.0, "a")
        val b = photo(3.0, "b")
        val before = placed(layers = listOf(layer(3.0, 4.0, "old")))
        val now = placed(layers = listOf(layer(3.0, 4.0, "old"), layer(3.0, 4.0, "new")))
        val after = MontageRules.settle(listOf(a, b), before, listOf(a.copy(photoDuration = 1.0), b), now, duration)
        near(2.0, after.layers.first { it.id == "old" }.start)
        near(3.0, after.layers.first { it.id == "new" }.start)
    }

    @Test
    fun `depuis l'etat du debut du geste, raccourcir puis rallonger rend tout`() {
        val a = photo(2.0, "a")
        val b = photo(3.0, "b")
        val before = placed(layers = listOf(layer(3.0, 4.0)), sounds = listOf(sound(4.0, 1.0)))
        // Le film raccourci à 1,5 s : l'élément est retiré, le son aussi.
        val short = listOf(a, b.copy(photoDuration = 0.5))
        val shrunk = MontageRules.fit(1.5, MontageRules.settle(listOf(a, b), before, short, before, duration))
        assertTrue(shrunk.layers.isEmpty() && shrunk.sounds.isEmpty())
        // Rallongé dans le même geste : tout revient à sa place.
        val back = MontageRules.fit(5.0, MontageRules.settle(listOf(a, b), before, listOf(a, b), shrunk, duration))
        near(3.0, back.layers.single().start)
        near(4.0, back.sounds.single().start)
        near(1.0, back.sounds.single().length)
    }

    @Test
    fun `des prises inchangees ne decalent rien`() {
        val a = photo(2.0, "a")
        val before = placed(layers = listOf(layer(2.0 - frame / 3, 2.5)))
        val after = MontageRules.settle(listOf(a), before, listOf(a), before, duration)
        assertEquals(before.layers, after.layers)
    }

    @Test
    fun `ce qui finit apres le film est rogne a sa fin`() {
        val fitted = MontageRules.fit(5.0, placed(layers = listOf(layer(4.0, 7.0)), texts = listOf(text(3.0, 6.0)), sounds = listOf(sound(2.0, 10.0))))
        near(5.0, fitted.layers.single().end)
        near(5.0, fitted.texts.single().end)
        near(3.0, fitted.sounds.single().length)
    }

    @Test
    fun `ce qui commence a moins d'une demi-image de la fin, ou apres, est retire`() {
        val fitted = MontageRules.fit(
            5.0,
            placed(
                layers = listOf(layer(5.0 - frame / 4, 6.0), layer(6.0, 7.0, "after")),
                texts = listOf(text(5.0, 0.0), text(5.5, 6.0)),
                sounds = listOf(sound(5.0, 1.0), sound(4.0, 0.5, "kept")),
            ),
        )
        assertTrue(fitted.layers.isEmpty())
        assertTrue(fitted.texts.isEmpty())
        assertEquals(listOf("kept"), fitted.sounds.map { it.id })
    }

    @Test
    fun `tout tombe sur une image`() {
        val fitted = MontageRules.fit(10.0, placed(layers = listOf(layer(1.011, 2.049)), sounds = listOf(sound(0.51, 1.234))))
        near(MontageRules.onFrame(1.011), fitted.layers.single().start)
        near(MontageRules.onFrame(2.049), fitted.layers.single().end)
        near(MontageRules.onFrame(1.234), fitted.sounds.single().length)
    }

    @Test
    fun `le son des prises video suit leur place, leur coupe, leur volume`() {
        val photoClip = photo(2.0, "p")
        val video = StudioClip(id = "v", itemKey = "vid", edit = MediaEdit(trimStart = 1.5, trimEnd = 4.5, volume = 80, fadeIn = 0.5))
        val muted = StudioClip(id = "m", itemKey = "vid", edit = MediaEdit(volume = 0, trimEnd = 2.0))
        val length: (StudioClip) -> Double = { if (it.itemKey == "vid") (it.edit.trimEnd - it.edit.trimStart) / it.edit.speed else it.photoDuration }
        val pieces = MontageRules.clipSounds(listOf(photoClip, video, muted), length) { it.itemKey == "vid" }
        val piece = pieces.single()
        assertEquals("v", piece.id)
        assertEquals("vid", piece.fileId)
        near(2.0, piece.start)
        near(1.5, piece.offset)
        near(3.0, piece.length)
        assertEquals(80, piece.volume)
        near(0.5, piece.fadeIn)
    }

    @Test
    fun `l'aimantation ne prend jamais les bords de ce qu'on tire`() {
        val clips = listOf(photo(2.0, "a"), photo(3.0, "b"), photo(1.0, "c"))
        val things = placed(layers = listOf(layer(1.0, 1.5, "l")), sounds = listOf(sound(3.5, 0.5, "s")))
        val forLayer = MontageRules.marks(9.0, clips, duration, things, "l")
        assertTrue(1.0 !in forLayer && 1.5 !in forLayer)
        assertTrue(listOf(9.0, 0.0, 6.0, 2.0, 5.0, 4.0).all { it in forLayer })
        // Une prise : ni son début, ni celui de la suivante, ni la fin du film, ni ce qui la suit.
        val forClip = MontageRules.marks(9.0, clips, duration, things, "b")
        assertTrue(2.0 !in forClip && 5.0 !in forClip && 6.0 !in forClip)
        assertTrue(1.0 in forClip && 4.0 in forClip && 0.0 in forClip)
    }

    @Test
    fun `la portee est de trois images, ou huit dp a l'ecran`() {
        near(3 * frame, MontageRules.reach(240f))
        near(8.0 / 36, MontageRules.reach(36f))
        assertEquals(2.0, MontageRules.nearest(2.05, listOf(0.0, 2.0, 5.0), MontageRules.reach(36f)))
        assertNull(MontageRules.nearest(2.5, listOf(0.0, 2.0, 5.0), MontageRules.reach(36f)))
    }

    // ─── Les pistes Son et le mixeur (règles S4) ───

    private fun piece(start: Double, length: Double, lane: Int = 0, id: String = "p$start-$lane", volume: Int = 100) =
        StudioSoundPiece(id = id, fileId = "f", start = start, length = length, lane = lane, volume = volume)

    @Test
    fun `on entend chaque morceau au volume de sa piste, une piste muette se tait`() {
        val sounds = listOf(piece(0.0, 10.0, lane = 0, volume = 80), piece(0.0, 10.0, lane = 1), piece(0.0, 10.0, lane = 2))
        val lanes = listOf(Montage.SoundLane(volume = 50), Montage.SoundLane(muted = true))
        val heard = MontageRules.audible(sounds, lanes, 5.0, solo = null, clipsSpeak = false)
        assertEquals(listOf(40, 0, 100), heard.map { it.volume })
    }

    @Test
    fun `seule fait taire les autres pistes, sans rien changer d'autre`() {
        val sounds = listOf(piece(0.0, 10.0, lane = 0), piece(0.0, 10.0, lane = 1))
        val heard = MontageRules.audible(sounds, emptyList(), 5.0, solo = 1, clipsSpeak = false)
        assertEquals(listOf(0, 100), heard.map { it.volume })
        assertEquals(sounds.map { it.copy(volume = 0) }.first(), heard.first())
    }

    @Test
    fun `une piste qui baisse descend au quart quand une autre piste joue`() {
        val music = piece(0.0, 20.0, lane = 0)
        val voice = piece(5.0, 5.0, lane = 1)
        val lanes = listOf(Montage.SoundLane(ducked = true))
        // La voix parle : la musique descend à 25 %.
        assertEquals(25, MontageRules.audible(listOf(music, voice), lanes, 7.0, solo = null, clipsSpeak = false)[0].volume)
        // La voix s'est tue : la musique revient.
        assertEquals(100, MontageRules.audible(listOf(music, voice), lanes, 12.0, solo = null, clipsSpeak = false)[0].volume)
        // Le son des prises la fait baisser aussi.
        assertEquals(25, MontageRules.audible(listOf(music), lanes, 12.0, solo = null, clipsSpeak = true)[0].volume)
        // Une voix muette, ou à 0 %, ne fait rien baisser.
        val mutedVoice = listOf(Montage.SoundLane(ducked = true), Montage.SoundLane(muted = true))
        assertEquals(100, MontageRules.audible(listOf(music, voice), mutedVoice, 7.0, solo = null, clipsSpeak = false)[0].volume)
        assertEquals(100, MontageRules.audible(listOf(music, voice.copy(volume = 0)), lanes, 7.0, solo = null, clipsSpeak = false)[0].volume)
    }

    @Test
    fun `deux pistes qui baissent toutes deux ne se font pas baisser l'une l'autre`() {
        val lanes = listOf(Montage.SoundLane(ducked = true), Montage.SoundLane(ducked = true, volume = 60))
        val heard = MontageRules.audible(listOf(piece(0.0, 10.0, lane = 0), piece(0.0, 10.0, lane = 1)), lanes, 5.0, solo = null, clipsSpeak = false)
        assertEquals(listOf(100, 60), heard.map { it.volume })
    }

    @Test
    fun `deux morceaux d'une meme piste qui se chevauchent se fondent l'un dans l'autre`() {
        val a = piece(0.0, 10.0, id = "a")
        val b = piece(8.0, 10.0, id = "b")
        val settled = MontageRules.settleFades(listOf(a, b))
        near(2.0, settled[0].fadeOut)
        near(2.0, settled[1].fadeIn)
        near(0.0, settled[0].fadeIn)
        near(0.0, settled[1].fadeOut)
    }

    @Test
    fun `sur deux pistes, un chevauchement n'est pas un fondu croise`() {
        val sounds = listOf(piece(0.0, 10.0, lane = 0, id = "a"), piece(8.0, 10.0, lane = 1, id = "b"))
        assertEquals(sounds, MontageRules.settleFades(sounds))
    }

    @Test
    fun `un fondu ne depasse ni la moitie de son morceau ni dix secondes`() {
        val short = MontageRules.settleFades(listOf(piece(0.0, 4.0, id = "a"), piece(1.0, 29.0, id = "b")))
        near(2.0, short[0].fadeOut)
        near(3.0, short[1].fadeIn)
        val long = MontageRules.settleFades(listOf(piece(0.0, 40.0, id = "a"), piece(15.0, 45.0, id = "b")))
        near(10.0, long[0].fadeOut)
        near(10.0, long[1].fadeIn)
        // Un fondu choisi trop long est ramené lui aussi.
        val chosen = MontageRules.settleFades(listOf(piece(0.0, 6.0, id = "c").copy(fadeIn = 5.0)))
        near(3.0, chosen[0].fadeIn)
    }

    @Test
    fun `le croisement allonge les fondus choisis, separes ils y reviennent`() {
        val a = piece(0.0, 10.0, id = "a").copy(fadeOut = 0.5)
        val b = piece(8.0, 10.0, id = "b")
        val crossed = MontageRules.settleFades(listOf(a, b))
        near(2.0, crossed[0].fadeOut)
        near(0.5, crossed[0].chosenFadeOut ?: -1.0)
        // B s'éloigne : A retrouve le fondu choisi à la main.
        val apart = MontageRules.settleFades(listOf(crossed[0], crossed[1].copy(start = 12.0)))
        near(0.5, apart[0].fadeOut)
        near(0.0, apart[1].fadeIn)
    }

    @Test
    fun `des fondus deja en regle ne changent rien, pas meme les fondus choisis`() {
        val sounds = listOf(piece(0.0, 10.0, id = "a").copy(fadeIn = 1.0), piece(12.0, 5.0, id = "b"))
        val settled = MontageRules.settleFades(sounds)
        assertEquals(sounds, settled)
        assertNull(settled[0].chosenFadeIn)
    }

    @Test
    fun `un morceau se pose sur la premiere piste libre a cet endroit`() {
        assertEquals(0, MontageRules.freeLane(emptyList(), 0.0, 5.0))
        val sounds = listOf(piece(0.0, 10.0, lane = 0, id = "a"), piece(2.0, 4.0, lane = 1, id = "b"))
        assertEquals(2, MontageRules.freeLane(sounds, 3.0, 5.0))
        assertEquals(1, MontageRules.freeLane(sounds, 7.0, 9.0))
        // Bout à bout, ce n'est pas un chevauchement.
        assertEquals(0, MontageRules.freeLane(sounds, 10.0, 12.0))
        // Le morceau qu'on déplace ne gêne pas sa propre place.
        assertEquals(0, MontageRules.freeLane(sounds, 3.0, 5.0, ignoring = "a"))
    }

    @Test
    fun `huit pistes pleines, le morceau va sur la derniere`() {
        val sounds = (0 until Montage.SOUND_LANES).map { piece(0.0, 10.0, lane = it, id = "s$it") }
        assertEquals(Montage.SOUND_LANES - 1, MontageRules.freeLane(sounds, 2.0, 3.0))
    }

    @Test
    fun `un vieux brouillon range ses morceaux qui se chevauchent sur des pistes distinctes`() {
        val sounds = listOf(
            piece(0.0, 10.0, id = "a"),
            piece(5.0, 10.0, id = "b"),
            // A commence quand B finit (à un centième près) : il reprend la piste de A, libre.
            piece(10.0, 3.0, id = "c"),
            piece(15.0, 2.0, id = "d"),
        )
        val arranged = MontageRules.arrangeLanes(sounds)
        assertEquals(listOf("a", "b", "c", "d"), arranged.map { it.id })
        assertEquals(listOf(0, 1, 0, 0), arranged.map { it.lane })
        // Rien d'autre ne change.
        assertEquals(sounds.map { it.copy(lane = 0) }, arranged.map { it.copy(lane = 0) })
    }

    @Test
    fun `le rangement suit l'ordre des debuts, pas l'ordre de la liste`() {
        val arranged = MontageRules.arrangeLanes(listOf(piece(6.0, 4.0, id = "late"), piece(0.0, 8.0, id = "early")))
        assertEquals(listOf(1, 0), arranged.map { it.lane })
    }

    @Test
    fun `plus de huit morceaux superposes, les derniers vont sur la derniere piste`() {
        val arranged = MontageRules.arrangeLanes((0 until 10).map { piece(it * 0.1, 20.0, id = "s$it") })
        assertEquals((0 until 8).toList() + listOf(7, 7), arranged.map { it.lane })
    }

    // ─── Une piste joue un morceau à la fois, deux le temps d'un fondu croisé ───

    @Test
    fun `le fondu croise permis vaut dix secondes, et jamais plus de la moitie de l'un ou de l'autre`() {
        near(10.0, MontageRules.crossfadeLimit(piece(0.0, 40.0), piece(0.0, 30.0)))
        near(2.0, MontageRules.crossfadeLimit(piece(0.0, 4.0), piece(0.0, 30.0)))
        near(1.5, MontageRules.crossfadeLimit(piece(0.0, 30.0), piece(0.0, 3.0)))
    }

    @Test
    fun `un morceau tient sur une piste s'il ne couvre ses voisins que d'un fondu croise permis`() {
        val a = piece(0.0, 10.0, id = "a")
        assertTrue(MontageRules.fits(listOf(a), piece(5.0, 10.0, id = "b"), 0))
        assertTrue(!MontageRules.fits(listOf(a), piece(4.0, 10.0, id = "b"), 0))
        assertTrue(MontageRules.fits(listOf(a), piece(2.0, 4.0, id = "b"), 1))
    }

    @Test
    fun `le morceau qu'on vient de bouger cede et va sur la piste la plus proche ou il tient`() {
        val a = piece(0.0, 10.0, id = "a")
        val b = piece(2.0, 6.0, lane = 0, id = "b")
        val c = piece(0.0, 10.0, lane = 1, id = "c")
        val settled = MontageRules.settleLanes(listOf(a, b, c), moved = "b")
        // Piste 2 prise par C : B va sur la piste 3.
        assertEquals(listOf(0, 2, 1), settled.map { it.lane })
        assertEquals(listOf(0.0, 2.0, 0.0), settled.map { it.start })
    }

    @Test
    fun `c'est celui qu'on bouge qui cede, meme s'il commence avant`() {
        val a = piece(4.0, 10.0, id = "a")
        val moved = piece(0.0, 10.0, id = "m")
        val settled = MontageRules.settleLanes(listOf(a, moved), moved = "m")
        assertEquals(0, settled[0].lane)
        assertEquals(1, settled[1].lane)
    }

    @Test
    fun `sans piste libre, le morceau se cale juste apres son voisin, en fondu croise`() {
        val full = (1 until Montage.SOUND_LANES).map { piece(0.0, 30.0, lane = it, id = "f$it") }
        val a = piece(0.0, 10.0, id = "a")
        val b = piece(3.0, 8.0, id = "b")
        val settled = MontageRules.settleLanes(full + a + b, moved = "b")
        val placed = settled.first { it.id == "b" }
        assertEquals(0, placed.lane)
        near(6.0, placed.start)
        // Il ne reste que le fondu croisé permis : jamais trois morceaux à la fois.
        near(MontageRules.crossfadeLimit(a, placed), a.end - placed.start)
    }

    @Test
    fun `trois morceaux empiles sur une piste se repartissent`() {
        val sounds = listOf(piece(0.0, 10.0, id = "a"), piece(1.0, 10.0, id = "b"), piece(2.0, 10.0, id = "c"))
        val settled = MontageRules.settleLanes(sounds)
        assertEquals(listOf(0, 1, 2), settled.map { it.lane })
        for (lane in 0 until Montage.SOUND_LANES) {
            val row = settled.filter { it.lane == lane }
            row.forEach { assertTrue(MontageRules.fits(settled, it, lane)) }
        }
    }

    @Test
    fun `des morceaux deja en regle ne bougent pas`() {
        val sounds = listOf(piece(0.0, 10.0, id = "a"), piece(8.0, 10.0, id = "b"), piece(17.0, 5.0, id = "c"))
        assertEquals(sounds, MontageRules.settleLanes(sounds))
    }

    @Test
    fun `tirer un bord s'arrete au fondu croise permis avec le voisin de piste`() {
        val before = piece(0.0, 10.0, id = "a")
        val after = piece(30.0, 30.0, id = "c")
        val other = piece(0.0, 60.0, lane = 1, id = "x")
        val moved = piece(12.0, 10.0, id = "b")
        val (earliest, latest) = MontageRules.edgeBounds(listOf(before, after, other, moved), moved)
        // Début : au plus la moitié de A (5 s) dans A ; fin : au plus 10 s dans C (la piste 2 ne compte pas).
        near(5.0, earliest)
        near(40.0, latest)
        val (free, open) = MontageRules.edgeBounds(listOf(moved), moved)
        near(0.0, free)
        assertEquals(Double.POSITIVE_INFINITY, open)
    }

    @Test
    fun `le bord tire ne couvre jamais plus de la moitie du morceau lui-meme`() {
        val a = piece(0.0, 30.0, id = "a")
        val b = piece(28.0, 4.0, id = "b")
        // B finit à 32 : son début ne recule pas avant 2 × 30 − 32 = 28, il ne couvre A que de sa propre moitié.
        near(28.0, MontageRules.edgeBounds(listOf(a, b), b).first)
    }

    // ─── Le son de la vidéo dans le mixeur ───

    private fun heard(
        sounds: List<StudioSoundPiece>,
        lanes: List<Montage.SoundLane> = emptyList(),
        clipLane: Montage.SoundLane = Montage.SoundLane(),
        time: Double = 5.0,
        solo: Int? = null,
    ) = MontageRules.heardMontage(sounds, lanes, clipLane, listOf(piece(0.0, 10.0, lane = 0, id = "clip", volume = 80)), time, solo)
        .associate { it.id to it.volume }

    @Test
    fun `le son de la video passe par sa ligne du mixeur`() {
        assertEquals(40, heard(emptyList(), clipLane = Montage.SoundLane(volume = 50))["clip"])
        assertEquals(0, heard(emptyList(), clipLane = Montage.SoundLane(muted = true))["clip"])
    }

    @Test
    fun `seule sur une piste fait taire la video, seule sur la video fait taire les pistes`() {
        val music = piece(0.0, 10.0, lane = 1, id = "m")
        assertEquals(mapOf("m" to 100, "clip" to 0), heard(listOf(music), solo = 1))
        assertEquals(mapOf("m" to 0, "clip" to 80), heard(listOf(music), solo = MontageRules.VIDEO_LANE))
    }

    @Test
    fun `la video qui baisse descend au quart sous une piste qui parle, et ne fait plus baisser les pistes`() {
        val music = piece(0.0, 10.0, lane = 0, id = "m")
        val ducked = Montage.SoundLane(ducked = true)
        // Une piste Son joue : la vidéo descend à 25 %.
        assertEquals(20, heard(listOf(music), clipLane = ducked)["clip"])
        // Une piste qui baisse elle aussi : la musique reste entière, la vidéo aussi.
        assertEquals(mapOf("m" to 100, "clip" to 80), heard(listOf(music), lanes = listOf(ducked), clipLane = ducked))
        // Une piste muette ne parle pas.
        assertEquals(80, heard(listOf(music), lanes = listOf(Montage.SoundLane(muted = true)), clipLane = ducked)["clip"])
        // Hors du morceau, la vidéo revient.
        assertEquals(80, heard(listOf(music.copy(start = 20.0)), clipLane = ducked)["clip"])
    }

    @Test
    fun `la video qui parle fait baisser une piste reglee pour, sauf si elle est muette`() {
        val music = piece(0.0, 10.0, lane = 0, id = "m")
        val ducked = listOf(Montage.SoundLane(ducked = true))
        assertEquals(25, heard(listOf(music), lanes = ducked)["m"])
        assertEquals(100, heard(listOf(music), lanes = ducked, clipLane = Montage.SoundLane(muted = true))["m"])
    }
}
