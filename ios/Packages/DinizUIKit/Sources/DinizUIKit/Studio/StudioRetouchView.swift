import AVFoundation
import AVKit
import DinizDomain
import SwiftUI

/// Retoucher, entre le choix et la publication. En bas, les outils en mots soulignés ; en haut, les médias du carrousel
/// (chacun garde ses retouches). Rien n'est appliqué à l'original : ce sont des réglages, le serveur fait le rendu.
struct StudioRetouchView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    @State private var tool: Tool = .filters
    /// Filtre et intensité : sur le média choisi (par défaut) ou sur tous ceux du carrousel.
    @State private var appliesToAll = false
    /// La famille de filtres affichée ; vide : toutes.
    @State private var family = ""
    @State private var adjustment: Adjustment = .exposure
    @State private var showsOriginal = false
    /// Le texte choisi sur l'aperçu, et celui qu'on écrit (nouveau ou réécrit).
    @State private var textSelection: UUID?
    @State private var writing: Writing?
    @State private var reorder = StudioReorder()
    /// La musique de la publication : le passage joué en boucle sur l'aperçu, sa pastille, son écran.
    @State private var music = StudioMusicPlayback()
    /// Redresser : la toile seule, ou avec son cadre (les deux contours trouvés).
    @State private var redressFrame = false

    enum Tool: String, CaseIterable {
        case cut = "Couper", cover = "Couverture", filters = "Filtres", adjust = "Réglages", crop = "Recadrer", redress = "Redresser"

        /// Le libellé affiché, dans la langue de l'app (la valeur brute reste l'identifiant).
        var label: String {
            switch self {
            case .cut: String(localized: "Couper")
            case .cover: String(localized: "Couverture")
            case .filters: String(localized: "Filtres")
            case .adjust: String(localized: "Réglages")
            case .crop: String(localized: "Recadrer")
            case .redress: String(localized: "Redresser")
            }
        }
    }

    /// Un texte en cours d'écriture : `layerID` nul pour un nouveau.
    struct Writing: Identifiable {
        let id = UUID()
        let layerID: UUID?
        /// Le texte tel qu'il s'ouvre dans l'écran d'écriture.
        let layer: TextLayer
    }

    @Environment(\.horizontalSizeClass) private var sizeClass

    var body: some View {
        VStack(spacing: 10) {
            StudioBar(leading: "‹", title: String(localized: "Façonner"), trailing: String(localized: "Suivant"), onLeading: onBack, onTrailing: onNext)
            StudioSteps(current: .shape, isDuel: !session.draft.battleID.isEmpty)
            mediaStrip
            if let item = session.selected {
                preview(item)
                hintRow(item)
                panel(item)
                // Le vide passe en dernier : l'aperçu prend d'abord la place qui reste.
                Spacer(minLength: 0).layoutPriority(-1)
                StudioWords(options: tools(for: item), selection: $tool, label: \.label, spacing: 26, underlineRow: false)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, DinizSpacing.lg)
                    .padding(.bottom, DinizSpacing.sm)
            } else {
                Spacer()
            }
        }
        .foregroundStyle(.white)
        .onChange(of: session.selectedIndex) { _, _ in
            textSelection = nil
            if let item = session.selected, !tools(for: item).contains(tool) { tool = .filters }
        }
        .studioMusic(music, session: session)
        .studioTextEditor(item: $writing) { writing in
            StudioTextEditor(layer: writing.layer, palette: StudioText.palette(for: session.selected?.preview), backdrop: session.selected?.preview) { result in
                if let item = session.selected { finishWriting(writing, result: result, on: item) } else { withoutSlide { self.writing = nil } }
            }
        }
    }

    private func tools(for item: StudioItem) -> [Tool] {
        item.isVideo ? [.cut, .cover, .filters, .adjust, .crop] : [.filters, .adjust, .crop, .redress]
    }

    // MARK: - La musique

    /// La note et la pastille du morceau : pour toute la publication (jouée en boucle sur les photos, ou par-dessus la
    /// vidéo), sauf pour un morceau publié seul et pendant le recadrage.
    private var showsMusic: Bool { !session.isTrack && tool != .crop }

    // MARK: - Le texte

    /// Écrire : réécrire le texte `layerID`, ou un nouveau, posé en `at` (au milieu par défaut).
    private func startWriting(on item: StudioItem, layerID: UUID? = nil, at: (x: Double, y: Double)? = nil) {
        let layer = layerID.flatMap { id in item.edit.texts.first { $0.id == id } }
            ?? TextLayer(text: "", style: .simple, x: at?.x ?? 0.5, y: at?.y ?? 0.5, size: 0.08, font: .simple)
        withoutSlide { writing = Writing(layerID: layerID, layer: layer) }
    }

    /// Annulé : rien ne change. Un texte vidé est retiré.
    private func finishWriting(_ writing: Writing, result: StudioTextEditor.Result?, on item: StudioItem) {
        withoutSlide { self.writing = nil }
        guard let result else { return }
        let written = result.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if let id = writing.layerID, let index = item.edit.texts.firstIndex(where: { $0.id == id }) {
            if written.isEmpty {
                item.edit.texts.remove(at: index)
                textSelection = nil
            } else {
                item.edit.texts[index].text = written
                apply(result, to: &item.edit.texts[index])
            }
        } else if !written.isEmpty {
            // Un nouveau texte garde l'endroit où l'on a touché l'image.
            var layer = TextLayer(text: written, x: writing.layer.x, y: writing.layer.y)
            apply(result, to: &layer)
            item.edit.texts.append(layer)
            textSelection = layer.id
        } else {
            return
        }
        session.scheduleSave()
    }

    private func apply(_ result: StudioTextEditor.Result, to layer: inout TextLayer) {
        layer.style = result.style
        layer.color = result.color
        layer.font = result.font
        layer.align = result.align
        layer.size = result.size
    }

    // MARK: - Les médias du carrousel

    private var mediaStrip: some View {
        HStack(spacing: 8) {
            ForEach(Array(session.items.enumerated()), id: \.element.id) { index, item in
                ZStack(alignment: .topLeading) {
                    Group {
                        if let image = item.preview { Image(uiImage: image).resizable().scaledToFill() } else { Color.white.opacity(0.1) }
                    }
                    .frame(width: 34, height: 42)
                    .clipShape(RoundedRectangle(cornerRadius: 6))
                    .overlay(RoundedRectangle(cornerRadius: 6).stroke(.white, lineWidth: index == session.selectedIndex ? 2 : 0))
                    .opacity(index == session.selectedIndex ? 1 : 0.5)
                    Text("\(index + 1)")
                        .font(DinizFont.interface(9, weight: .bold))
                        .foregroundStyle(.black)
                        .frame(width: 14, height: 14)
                        .background(Circle().fill(.white))
                        .padding(3)
                }
                .overlay(alignment: .bottom) {
                    // Le filtre de chaque média, sous sa vignette : chacun peut avoir le sien.
                    Text(item.edit.filter.isEmpty ? String(localized: "Original") : item.edit.filter)
                        .font(DinizFont.interface(8.5, weight: index == session.selectedIndex ? .semibold : .regular))
                        .foregroundStyle(.white.opacity(index == session.selectedIndex ? 0.95 : 0.5))
                        .lineLimit(1)
                        .frame(width: 44)
                        .offset(y: 13)
                }
                .onTapGesture { session.selectedIndex = index }
                .studioReorderable(index: index, ids: session.items.map(\.id), step: 42, state: $reorder, onMove: session.moveItem)
                .accessibilityLabel("Média \(index + 1), filtre \(item.edit.filter.isEmpty ? String(localized: "Original") : item.edit.filter)")
                .accessibilityAddTraits(index == session.selectedIndex ? [.isButton, .isSelected] : .isButton)
            }
        }
        .frame(height: 46)
        .padding(.bottom, 12)
    }

    // MARK: - L'aperçu

    @ViewBuilder
    private func preview(_ item: StudioItem) -> some View {
        Group {
            if item.isVideo, let url = item.videoURL {
                StudioVideoPreview(url: url, edit: item.edit, filters: session.center.filters, aspect: session.draft.aspect)
            } else if tool == .crop {
                StudioCropper(item: item, aspect: session.draft.aspect, filters: session.center.filters) { session.scheduleSave() }
            } else if tool == .redress {
                StudioRedresser(item: item, filters: session.center.filters, frame: $redressFrame) { session.scheduleSave() }
            } else {
                StudioPhotoPreview(item: item, aspect: session.draft.aspect, filters: session.center.filters, showsOriginal: showsOriginal)
                    .onLongPressGesture(minimumDuration: 0.12, maximumDistance: 40, pressing: { showsOriginal = $0 }, perform: {})
            }
        }
        .overlay {
            // Les textes, comme dans une story : visibles et maniables dans tous les outils (sauf au recadrage, où
            // l'image n'est pas encore coupée) ; on les glisse, on les pince, on les touche pour les réécrire.
            if tool != .crop, tool != .redress {
                StudioTextCanvas(
                    texts: Binding(get: { item.edit.texts }, set: { item.edit.texts = $0 }),
                    contentAspect: StudioText.contentAspect(item, aspect: session.draft.aspect), isEditing: true,
                    selection: $textSelection, onChange: { session.scheduleSave() }, onEdit: { startWriting(on: item, layerID: $0) },
                    isStory: true
                )
            }
        }
        // Pincer n'importe où sur l'image agrandit, réduit ou tourne le texte choisi.
        .modifier(StudioTextPinch(
            texts: Binding(get: { item.edit.texts }, set: { item.edit.texts = $0 }), selection: $textSelection,
            isEnabled: tool != .crop && tool != .redress, onEnd: { session.scheduleSave() }
        ))
        .overlay(alignment: .topTrailing) {
            // « Aa » écrit un nouveau texte ; la note ouvre la musique.
            if tool != .crop, tool != .redress {
                HStack(spacing: 0) {
                    StudioTextButton { startWriting(on: item) }
                    if showsMusic { StudioMusicNote { music.openFromNote(session) } }
                }
                .padding(4)
            }
        }
        .overlay(alignment: .bottomLeading) {
            if showsMusic, session.hasSoundMix || session.sound != nil {
                music.pill(session).padding(10)
            }
        }
        .frame(maxWidth: .infinity)
        // iPad : l'image se retouche en grand. Petit iPhone, ou panneau plus haut : l'aperçu rétrécit, pour que la barre
        // du haut (« Suivant ») et les outils du bas restent toujours à l'écran.
        .frame(minHeight: 120, maxHeight: sizeClass == .regular ? 560 : 372)
        .background(Color.white.opacity(0.04))
        .clipped()
    }

    @ViewBuilder
    private func hintRow(_ item: StudioItem) -> some View {
        HStack {
            switch tool {
            case .filters:
                if session.items.count > 1 {
                    // Chaque média peut avoir son filtre ; « Tous les médias » applique le même à tout le carrousel.
                    scopeChoice(item)
                    Spacer()
                } else {
                    Text(item.isVideo ? String(localized: "L'aperçu suit le rendu final") : String(localized: "Maintiens l'image : l'original"))
                    Spacer()
                }
            case .adjust:
                let count = item.edit.touched.count
                Text(count == 0 ? String(localized: "Fais glisser la règle ; deux touchers la remettent à zéro") : String(localized: "\(count) réglages · un point sous chacun"))
                Spacer()
                if count > 0 {
                    StudioAction(title: String(localized: "Réinitialiser"), isPrimary: true) {
                        item.edit.adjust = [:]
                        session.scheduleSave()
                    }
                }
            case .crop:
                Text("Fais glisser le cadre")
                Spacer()
            case .redress:
                Text("Une toile, une page, une affiche prise de biais")
                Spacer()
            case .cut:
                Text("Garde \(studioClock(item.edit.trimStart)) → \(studioClock(trimEnd(item)))")
                Spacer()
                Text("\(Int(kept(item).rounded())) s sur \(Int(item.duration.rounded())) s")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .foregroundStyle(.white)
            case .cover:
                Text("Touche l'instant qui sera la couverture")
                Spacer()
            }
        }
        .font(DinizFont.interface(DinizFontSize.caption))
        .foregroundStyle(.white.opacity(0.5))
        .padding(.horizontal, DinizSpacing.lg)
        .frame(height: 22)
    }

    // MARK: - Les outils

    @ViewBuilder
    private func panel(_ item: StudioItem) -> some View {
        switch tool {
        case .filters: filtersPanel(item)
        case .adjust: adjustPanel(item)
        case .crop: cropPanel(item)
        case .redress: redressPanel(item)
        case .cut: cutPanel(item)
        case .cover: coverPanel(item)
        }
    }

    /// Redresser (C7) : ce qui est gardé, et la lumière de la pièce.
    private func redressPanel(_ item: StudioItem) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            StudioLabel(text: String(localized: "Ce qui est gardé"))
            StudioWords(options: [false, true], selection: $redressFrame, label: { $0 ? String(localized: "Avec le cadre") : String(localized: "La toile seule") },
                        size: DinizFontSize.body + 0.5, spacing: 22)
            StudioLabel(text: String(localized: "La lumière de la pièce"))
            StudioWords(options: [false, true], selection: Binding(get: { item.edit.neutral }, set: {
                item.edit.neutral = $0
                session.scheduleSave()
            }), label: { $0 ? String(localized: "Neutraliser le reflet jaune") : String(localized: "Garder") }, size: DinizFontSize.body + 0.5, spacing: 22)
            HStack {
                Text("Pour une peinture, un dessin, une affiche photographiés de biais : l'œuvre retrouve sa forme droite et ses couleurs.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
                    .fixedSize(horizontal: false, vertical: true)
                if !item.edit.corners.isEmpty {
                    StudioAction(title: String(localized: "Sans")) {
                        item.edit.corners = []
                        session.scheduleSave()
                    }
                }
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
    }

    /// « Ce média » ou « Tous les médias » : à qui s'appliquent le filtre et son intensité.
    private func scopeChoice(_ item: StudioItem) -> some View {
        HStack(spacing: 16) {
            ForEach([false, true], id: \.self) { all in
                let isOn = appliesToAll == all
                Text(all ? String(localized: "Tous les médias") : String(localized: "Ce média"))
                    .font(DinizFont.interface(DinizFontSize.caption, weight: isOn ? .semibold : .regular))
                    .foregroundStyle(.white.opacity(isOn ? 1 : 0.5))
                    .padding(.vertical, 3)
                    .overlay(alignment: .bottom) { if isOn { Rectangle().fill(.white).frame(height: 1.5) } }
                    .contentShape(Rectangle())
                    .onTapGesture {
                        appliesToAll = all
                        // Passer à « Tous » donne à tout le carrousel le filtre du média choisi.
                        if all { apply(filter: item.edit.filter, version: item.edit.filterVersion, intensity: item.edit.intensity, from: item) }
                    }
                    .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
            }
        }
    }

    private var families: [String] {
        var seen: [String] = []
        for preset in session.center.filters where !preset.family.isEmpty && !seen.contains(preset.family) {
            seen.append(preset.family)
        }
        return seen
    }

    private func filtersPanel(_ item: StudioItem) -> some View {
        let shown = family.isEmpty ? session.center.filters : session.center.filters.filter { $0.family == family }
        return VStack(spacing: 10) {
            if !families.isEmpty {
                StudioWords(options: [""] + families, selection: $family, label: { $0.isEmpty ? String(localized: "Tous") : $0 }, size: DinizFontSize.body, spacing: 18, underlineRow: false)
                    .padding(.horizontal, DinizSpacing.lg)
            }
            ScrollViewReader { reader in
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 10) {
                        filterTile(item, name: "", label: String(localized: "Original"))
                        ForEach(shown) { preset in filterTile(item, name: preset.name, label: preset.name).id(preset.name) }
                    }
                    .padding(.horizontal, DinizSpacing.lg)
                }
                .frame(height: 98)
                .onChange(of: family) { _, _ in reader.scrollTo(item.edit.filter.isEmpty ? nil : item.edit.filter, anchor: .center) }
            }
            if !item.edit.filter.isEmpty {
                StudioSlider(title: String(localized: "Intensité"), value: Binding(
                    get: { Double(item.edit.intensity) },
                    set: { value in
                        let intensity = Int(value.rounded())
                        for target in targets(item) where target.edit.filter == item.edit.filter { target.edit.intensity = intensity }
                        session.scheduleSave()
                    }
                ))
                .padding(.horizontal, DinizSpacing.lg)
            }
        }
    }

    /// Les médias que touche un choix de filtre : le média choisi, ou tout le carrousel.
    private func targets(_ item: StudioItem) -> [StudioItem] {
        appliesToAll && session.items.count > 1 ? session.items : [item]
    }

    private func apply(filter name: String, version: Int, intensity: Int, from item: StudioItem) {
        for target in targets(item) {
            target.edit.filter = name
            target.edit.filterVersion = version
            target.edit.intensity = intensity
        }
        session.scheduleSave()
    }

    private func filterTile(_ item: StudioItem, name: String, label: String) -> some View {
        let isOn = item.edit.filter == name
        return VStack(spacing: 6) {
            FilterThumb(item: item, filter: name, filters: session.center.filters)
                .frame(width: 62, height: 76)
                .clipShape(RoundedRectangle(cornerRadius: 8))
            Text(label)
                .font(DinizFont.interface(11.5, weight: isOn ? .semibold : .regular))
                .foregroundStyle(.white.opacity(isOn ? 1 : 0.55))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: 70)
                .padding(.bottom, 2)
                .overlay(alignment: .bottom) { if isOn { Rectangle().fill(.white).frame(height: 1.5) } }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            let version = session.center.filters.first { $0.name == name }?.version ?? 1
            apply(filter: name, version: version, intensity: name.isEmpty || item.edit.filter.isEmpty ? 100 : item.edit.intensity, from: item)
        }
        .accessibilityLabel("Filtre \(label)")
        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    private func adjustPanel(_ item: StudioItem) -> some View {
        VStack(spacing: 16) {
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(Adjustment.allCases) { candidate in
                            let isOn = candidate == adjustment
                            VStack(spacing: 6) {
                                Image(systemName: Self.symbol(candidate))
                                    .font(.system(size: 22, weight: .light))
                                    .foregroundStyle(.white.opacity(isOn ? 1 : 0.6))
                                    .frame(height: 26)
                                Text(candidate.label)
                                    .font(DinizFont.interface(10.5, weight: isOn ? .semibold : .regular))
                                    .foregroundStyle(.white.opacity(isOn ? 1 : 0.55))
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.8)
                                    .padding(.bottom, 2)
                                    .overlay(alignment: .bottom) { if isOn { Rectangle().fill(.white).frame(height: 1.5) } }
                                Circle()
                                    .fill(item.edit.value(candidate) != 0 && !isOn ? Color.white : .clear)
                                    .frame(width: 4, height: 4)
                            }
                            .frame(width: 86)
                            .id(candidate)
                            .contentShape(Rectangle())
                            .onTapGesture { withAnimation(.easeOut(duration: 0.15)) { adjustment = candidate } }
                            .accessibilityLabel(candidate.label)
                            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                        }
                    }
                    .padding(.horizontal, 10)
                }
                .onAppear { proxy.scrollTo(adjustment, anchor: .center) }
            }
            StudioRuler(
                value: Binding(
                    get: { Double(item.edit.value(adjustment)) },
                    set: { item.edit.set(adjustment, Int($0.rounded())); session.scheduleSave() }
                ),
                range: adjustment.isPositiveOnly ? 0...100 : -100...100
            )
            .id(adjustment)
        }
    }

    private func cropPanel(_ item: StudioItem) -> some View {
        VStack(spacing: 14) {
            StudioWords(
                options: PublicationAspect.allCases,
                selection: Binding(get: { session.draft.aspect }, set: { aspect in
                    session.draft.aspect = aspect
                    // Le format vaut pour tout le carrousel : chaque cadre repart du centre.
                    for other in session.items { other.edit.crop = .full }
                    session.scheduleSave()
                }),
                label: \.label, size: DinizFontSize.body + 1, spacing: 24
            )
            .padding(.horizontal, DinizSpacing.lg)
            StudioRuler(
                value: Binding(get: { item.edit.straighten }, set: { item.edit.straighten = $0; session.scheduleSave() }),
                range: -45...45, unit: "°"
            )
            HStack {
                StudioAction(title: String(localized: "Pivoter"), systemImage: "rotate.right") {
                    item.edit.quarterTurns = (item.edit.quarterTurns + 1) % 4
                    item.edit.crop = .full
                    session.scheduleSave()
                }
                Spacer()
                StudioAction(title: String(localized: "Miroir"), systemImage: "arrow.left.and.right.righttriangle.left.righttriangle.right") {
                    item.edit.mirror.toggle()
                    session.scheduleSave()
                }
                Spacer()
                StudioAction(title: String(localized: "Réinitialiser"), isPrimary: true) {
                    item.edit.crop = .full
                    item.edit.straighten = 0
                    item.edit.quarterTurns = 0
                    item.edit.mirror = false
                    session.scheduleSave()
                }
            }
            .padding(.horizontal, DinizSpacing.lg)
        }
    }

    private func cutPanel(_ item: StudioItem) -> some View {
        VStack(spacing: 12) {
            if let url = item.videoURL {
                StudioTrimmer(url: url, duration: item.duration, start: Binding(
                    get: { item.edit.trimStart }, set: { item.edit.trimStart = $0; session.scheduleSave() }
                ), end: Binding(
                    get: { trimEnd(item) }, set: { item.edit.trimEnd = $0 >= item.duration - 0.05 ? 0 : $0; session.scheduleSave() }
                ))
                .padding(.horizontal, DinizSpacing.lg)
            }
            HStack {
                Text("Vitesse")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(.white.opacity(0.7))
                Spacer()
                StudioWords(
                    options: Self.speeds,
                    selection: speedBinding(item),
                    label: Self.speedLabel,
                    size: DinizFontSize.body, spacing: 18, underlineRow: false
                )
                .fixedSize()
            }
            .padding(.horizontal, DinizSpacing.lg)
            StudioSlider(title: String(localized: "Son d'origine"), value: Binding(
                get: { Double(item.edit.volume) }, set: { item.edit.volume = Int($0.rounded()); session.scheduleSave() }
            ))
            .padding(.horizontal, DinizSpacing.lg)
        }
    }

    private static let speeds: [Double] = [0.5, 1, 1.5, 2]

    private static func speedLabel(_ speed: Double) -> String {
        switch speed {
        case 0.5: "0,5×"
        case 1.5: "1,5×"
        case 2: "2×"
        default: "1×"
        }
    }

    private func speedBinding(_ item: StudioItem) -> Binding<Double> {
        Binding(get: { item.edit.speed }, set: { speed in
            item.edit.speed = speed
            session.scheduleSave()
        })
    }

    private func coverPanel(_ item: StudioItem) -> some View {
        Group {
            if let url = item.videoURL {
                StudioCoverPicker(url: url, start: item.edit.trimStart, end: trimEnd(item), speed: item.edit.speed, time: Binding(
                    get: { item.edit.coverTime }, set: { item.edit.coverTime = $0; session.scheduleSave() }
                ))
                .padding(.horizontal, DinizSpacing.lg)
            }
        }
    }

    // MARK: - Utilitaires

    private func trimEnd(_ item: StudioItem) -> Double { item.edit.trimEnd > 0 ? item.edit.trimEnd : item.duration }
    private func kept(_ item: StudioItem) -> Double { max(trimEnd(item) - item.edit.trimStart, 0) / item.edit.speed }

    static func symbol(_ adjustment: Adjustment) -> String {
        switch adjustment {
        case .exposure: "plusminus.circle"
        case .brightness: "sun.max"
        case .contrast: "circle.lefthalf.filled"
        case .highlights: "sun.max.circle"
        case .shadows: "moon"
        case .saturation: "drop"
        case .vibrance: "drop.halffull"
        case .warmth: "thermometer.medium"
        case .tint: "paintpalette"
        case .sharpness: "diamond"
        case .structure: "square.grid.3x3"
        case .grain: "circle.grid.3x3"
        case .vignette: "circle.dashed"
        case .fade: "aqi.low"
        }
    }
}

func studioClock(_ seconds: Double) -> String {
    let total = max(Int(seconds.rounded()), 0)
    return "\(total / 60):\(String(format: "%02d", total % 60))"
}

// MARK: - Aperçus

/// La photo retouchée (géométrie et couleurs), recalculée quand un réglage change ; l'original en maintenant.
struct StudioPhotoPreview: View {
    let item: StudioItem
    let aspect: PublicationAspect
    let filters: [FilterPreset]
    let showsOriginal: Bool
    /// Vrai : la photo remplit son cadre (une vignette) ; faux : on la voit en entier.
    var fills = false
    @State private var rendered: UIImage?

    private struct Key: Equatable {
        let edit: MediaEdit
        let aspect: PublicationAspect
        let filters: Int
    }

    var body: some View {
        ZStack {
            if let shown = showsOriginal ? item.preview : (rendered ?? item.preview) {
                Image(uiImage: shown).resizable().aspectRatio(contentMode: fills ? .fill : .fit)
            }
        }
        .task(id: Key(edit: item.edit, aspect: aspect, filters: filters.count)) {
            guard let source = item.preview else { return }
            try? await Task.sleep(for: .milliseconds(40))
            guard !Task.isCancelled else { return }
            let edit = item.edit
            rendered = await Task.detached(priority: .userInitiated) {
                StudioLook.render(source, edit: edit, aspect: aspect, filters: filters, maxSide: 1400)
            }.value
        }
        .accessibilityLabel(showsOriginal ? "Photo d'origine" : "Photo retouchée")
    }
}

/// La vignette d'un filtre : le média avec ce filtre, à pleine intensité.
struct FilterThumb: View {
    let item: StudioItem
    let filter: String
    let filters: [FilterPreset]
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color.white.opacity(0.08)
            if let image { Image(uiImage: image).resizable().scaledToFill() }
        }
        .task(id: "\(item.id)-\(filter)-\(filters.count)") {
            guard let source = item.preview else { return }
            let edit = MediaEdit(filter: filter, intensity: 100)
            image = await Task.detached(priority: .utility) {
                StudioLook.render(source, edit: edit, aspect: .portrait, filters: filters, maxSide: 220)
            }.value
        }
    }
}

/// Recadrer : l'image tournée et redressée en entier, le cadre du format par-dessus ; on fait glisser le cadre.
struct StudioCropper: View {
    let item: StudioItem
    let aspect: PublicationAspect
    let filters: [FilterPreset]
    let onChange: () -> Void
    @State private var base: UIImage?
    @State private var dragStart: MediaEdit.Crop?

    private struct Key: Equatable {
        let turns: Int
        let mirror: Bool
        let straighten: Double
        let filter: String
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                if let base {
                    let fitted = fit(base.size, in: geo.size)
                    let frame = cropFrame(in: fitted, imageSize: base.size)
                    ZStack(alignment: .topLeading) {
                        Image(uiImage: base).resizable().frame(width: fitted.width, height: fitted.height)
                        Path { path in
                            path.addRect(CGRect(origin: .zero, size: fitted))
                            path.addRect(frame)
                        }
                        .fill(.black.opacity(0.6), style: FillStyle(eoFill: true))
                        CropFrame()
                            .frame(width: frame.width, height: frame.height)
                            .offset(x: frame.minX, y: frame.minY)
                    }
                    .frame(width: fitted.width, height: fitted.height)
                    .contentShape(Rectangle())
                    .gesture(DragGesture().onChanged { drag in
                        move(by: drag.translation, fitted: fitted, imageSize: base.size)
                    }.onEnded { _ in
                        dragStart = nil
                        onChange()
                    })
                } else {
                    ProgressView().tint(.white)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .task(id: Key(turns: item.edit.quarterTurns, mirror: item.edit.mirror, straighten: item.edit.straighten, filter: item.edit.filter)) {
            guard let source = item.preview else { return }
            var geometryOnly = item.edit
            geometryOnly.crop = .full
            let edit = geometryOnly
            base = await Task.detached(priority: .userInitiated) {
                StudioLook.render(source, edit: edit, aspect: .original, filters: filters, maxSide: 1200)
            }.value
        }
    }

    private func fit(_ size: CGSize, in box: CGSize) -> CGSize {
        let scale = min(box.width / size.width, box.height / size.height)
        return CGSize(width: size.width * scale, height: size.height * scale)
    }

    /// Le cadre à l'écran : celui de la retouche, sinon le format au centre (l'image entière en « Original »).
    private func cropFrame(in fitted: CGSize, imageSize: CGSize) -> CGRect {
        let c = item.edit.crop
        if !c.isFull { return CGRect(x: c.x * fitted.width, y: c.y * fitted.height, width: c.w * fitted.width, height: c.h * fitted.height) }
        let rect = StudioLook.centered(imageSize, aspect: aspect)
        return CGRect(
            x: rect.minX / imageSize.width * fitted.width, y: rect.minY / imageSize.height * fitted.height,
            width: rect.width / imageSize.width * fitted.width, height: rect.height / imageSize.height * fitted.height
        )
    }

    private func move(by translation: CGSize, fitted: CGSize, imageSize: CGSize) {
        guard aspect != .original else { return }
        if dragStart == nil {
            let frame = cropFrame(in: fitted, imageSize: imageSize)
            dragStart = MediaEdit.Crop(x: frame.minX / fitted.width, y: frame.minY / fitted.height, w: frame.width / fitted.width, h: frame.height / fitted.height)
        }
        guard let start = dragStart else { return }
        var next = start
        next.x = min(max(start.x + translation.width / fitted.width, 0), 1 - start.w)
        next.y = min(max(start.y + translation.height / fitted.height, 0), 1 - start.h)
        item.edit.crop = next
    }
}

/// Le cadre : un liseré, ses coins épais et la grille des tiers.
struct CropFrame: View {
    var body: some View {
        ZStack {
            Rectangle().stroke(.white.opacity(0.8), lineWidth: 1)
            GeometryReader { geo in
                Path { path in
                    for k in 1...2 {
                        let x = geo.size.width * CGFloat(k) / 3
                        let y = geo.size.height * CGFloat(k) / 3
                        path.move(to: CGPoint(x: x, y: 0)); path.addLine(to: CGPoint(x: x, y: geo.size.height))
                        path.move(to: CGPoint(x: 0, y: y)); path.addLine(to: CGPoint(x: geo.size.width, y: y))
                    }
                }
                .stroke(.white.opacity(0.35), lineWidth: 0.5)
                Path { path in
                    let w = geo.size.width, h = geo.size.height, l: CGFloat = 18
                    path.move(to: CGPoint(x: 0, y: l)); path.addLine(to: .zero); path.addLine(to: CGPoint(x: l, y: 0))
                    path.move(to: CGPoint(x: w - l, y: 0)); path.addLine(to: CGPoint(x: w, y: 0)); path.addLine(to: CGPoint(x: w, y: l))
                    path.move(to: CGPoint(x: 0, y: h - l)); path.addLine(to: CGPoint(x: 0, y: h)); path.addLine(to: CGPoint(x: l, y: h))
                    path.move(to: CGPoint(x: w - l, y: h)); path.addLine(to: CGPoint(x: w, y: h)); path.addLine(to: CGPoint(x: w, y: h - l))
                }
                .stroke(.white, style: StrokeStyle(lineWidth: 3, lineCap: .square))
            }
        }
        .allowsHitTesting(false)
    }
}

/// La vidéo en boucle sur le passage gardé, à sa vitesse et au volume choisi, avec les couleurs de la retouche.
struct StudioVideoPreview: View {
    let url: URL
    let edit: MediaEdit
    let filters: [FilterPreset]
    let aspect: PublicationAspect
    @State private var player = AVPlayer()
    @State private var observer: Any?

    private struct Key: Equatable { let edit: MediaEdit; let filters: Int }

    var body: some View {
        VideoPlayer(player: player)
            .disabled(true)
            .task(id: Key(edit: edit, filters: filters.count)) { await configure() }
            .onDisappear {
                player.pause()
                if let observer { player.removeTimeObserver(observer) }
                observer = nil
            }
    }

    private func configure() async {
        let asset = AVURLAsset(url: url)
        let item = AVPlayerItem(asset: asset)
        let edit = edit
        let filters = filters
        if let composition = try? await AVMutableVideoComposition.videoComposition(with: asset, applyingCIFiltersWithHandler: { request in
            request.finish(with: StudioLook.colors(request.sourceImage, edit: edit, filters: filters), context: nil)
        }) {
            item.videoComposition = composition
        }
        player.replaceCurrentItem(with: item)
        player.volume = Float(edit.volume) / 100
        let start = CMTime(seconds: edit.trimStart, preferredTimescale: 600)
        await player.seek(to: start, toleranceBefore: .zero, toleranceAfter: .zero)
        if let observer { player.removeTimeObserver(observer) }
        let end = edit.trimEnd
        observer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.1, preferredTimescale: 600), queue: .main) { [player] time in
            if end > 0, time.seconds >= end { player.seek(to: start, toleranceBefore: .zero, toleranceAfter: .zero) }
        }
        NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: .main) { [player] _ in
            player.seek(to: start, toleranceBefore: .zero, toleranceAfter: .zero)
            player.rate = Float(edit.speed)
        }
        player.rate = Float(edit.speed)
    }
}

/// Couper : la frise des images, deux poignées ; ce qui sort de la coupe est assombri.
struct StudioTrimmer: View {
    let url: URL
    let duration: Double
    @Binding var start: Double
    @Binding var end: Double
    @State private var frames: [UIImage] = []

    var body: some View {
        GeometryReader { geo in
            let width = geo.size.width
            let left = duration > 0 ? start / duration * width : 0
            let right = duration > 0 ? end / duration * width : width
            ZStack(alignment: .leading) {
                HStack(spacing: 0) {
                    ForEach(frames.indices, id: \.self) { k in
                        Image(uiImage: frames[k]).resizable().scaledToFill().frame(width: width / CGFloat(max(frames.count, 1)), height: 56).clipped()
                    }
                }
                .frame(width: width, height: 56)
                .clipShape(RoundedRectangle(cornerRadius: 8))
                Rectangle().fill(.black.opacity(0.65)).frame(width: max(left, 0), height: 56)
                Rectangle().fill(.black.opacity(0.65)).frame(width: max(width - right, 0), height: 56).offset(x: right)
                RoundedRectangle(cornerRadius: 9)
                    .strokeBorder(.white, style: StrokeStyle(lineWidth: 3))
                    .frame(width: max(right - left, 24), height: 62)
                    .offset(x: left)
                handle.offset(x: left - 6)
                    .gesture(DragGesture().onChanged { drag in
                        start = min(max(drag.location.x / width * duration, 0), end - 0.6)
                    })
                handle.offset(x: right - 6)
                    .gesture(DragGesture().onChanged { drag in
                        end = max(min(drag.location.x / width * duration, duration), start + 0.6)
                    })
            }
        }
        .frame(height: 62)
        .task(id: url) { frames = await Self.frames(url, count: 9) }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Coupe de la vidéo")
        .accessibilityValue("De \(studioClock(start)) à \(studioClock(end))")
    }

    private var handle: some View {
        RoundedRectangle(cornerRadius: 4).fill(.white)
            .frame(width: 12, height: 62)
            .overlay(Capsule().fill(Color(dinizHex: 0x0A0A0B)).frame(width: 2, height: 14))
            .contentShape(Rectangle().inset(by: -10))
    }

    static func frames(_ url: URL, count: Int) async -> [UIImage] {
        let asset = AVURLAsset(url: url)
        guard let duration = try? await asset.load(.duration).seconds, duration > 0 else { return [] }
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 160, height: 160)
        var images: [UIImage] = []
        for k in 0..<count {
            let time = CMTime(seconds: duration * (Double(k) + 0.5) / Double(count), preferredTimescale: 600)
            if let image = try? await generator.image(at: time).image { images.append(UIImage(cgImage: image)) }
        }
        return images
    }
}

/// La couverture : un instant de la vidéo coupée ; l'instant choisi est entouré.
struct StudioCoverPicker: View {
    let url: URL
    let start: Double
    let end: Double
    let speed: Double
    @Binding var time: Double
    @State private var frames: [(Double, UIImage)] = []

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(frames.indices, id: \.self) { k in
                    let (at, image) = frames[k]
                    let isOn = abs(at - time) < 0.01
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(width: 54, height: 72)
                        .clipShape(RoundedRectangle(cornerRadius: 6))
                        .overlay(RoundedRectangle(cornerRadius: 6).stroke(.white, lineWidth: isOn ? 2 : 0))
                        .opacity(isOn ? 1 : 0.6)
                        .onTapGesture { time = at }
                        .accessibilityLabel("Instant \(studioClock(at))")
                        .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                }
            }
        }
        .frame(height: 76)
        .task(id: "\(start)-\(end)") {
            let asset = AVURLAsset(url: url)
            let generator = AVAssetImageGenerator(asset: asset)
            generator.appliesPreferredTrackTransform = true
            generator.maximumSize = CGSize(width: 200, height: 200)
            var found: [(Double, UIImage)] = []
            for k in 0..<10 {
                let source = start + (end - start) * Double(k) / 9
                if let image = try? await generator.image(at: CMTime(seconds: source, preferredTimescale: 600)).image {
                    // L'instant se compte dans la vidéo coupée, à sa vitesse.
                    found.append(((source - start) / speed, UIImage(cgImage: image)))
                }
            }
            frames = found
        }
    }
}
