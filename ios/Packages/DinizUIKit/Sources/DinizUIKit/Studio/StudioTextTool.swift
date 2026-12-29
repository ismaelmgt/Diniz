import DinizDomain
import SwiftUI
import UIKit

/// L'outil Texte de la retouche : écrire par-dessus une photo ou une vidéo, choisir un style, une couleur et quand il
/// apparaît ; le glisser, le pincer, le tourner sur l'aperçu. Le serveur l'incruste au rendu.
@MainActor
enum StudioText {
    /// Le rapport largeur / hauteur de l'image publiée : celui du cadrage, sinon du format, sinon du média.
    static func contentAspect(_ item: StudioItem, aspect: PublicationAspect) -> Double {
        var size = item.size
        if item.edit.quarterTurns % 2 == 1 { size = CGSize(width: size.height, height: size.width) }
        guard size.width > 0, size.height > 0 else { return 4.0 / 5.0 }
        let crop = item.edit.crop
        if !crop.isFull { return Double(size.width) * crop.w / (Double(size.height) * crop.h) }
        return aspect.ratio ?? Double(size.width / size.height)
    }

    /// Combien de temps peut durer un texte : la vidéo gardée, ou dix secondes de regard sur une photo.
    static func span(_ item: StudioItem) -> Double {
        guard item.isVideo else { return 10 }
        let end = item.edit.trimEnd > 0 ? item.edit.trimEnd : item.duration
        return max((end - item.edit.trimStart) / item.edit.speed, 0.5)
    }

    /// Blanc, noir, puis trois couleurs tirées de l'image.
    static func palette(for image: UIImage?) -> [String] {
        var colors = ["#FFFFFF", "#0A0A0B"]
        guard let cgImage = image?.cgImage else { return colors }
        let side = 6
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        guard let context = CGContext(
            data: &pixels, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
            space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return colors }
        context.draw(cgImage, in: CGRect(x: 0, y: 0, width: side, height: side))
        var picked: [(Int, Int, Int)] = []
        let candidates = stride(from: 0, to: pixels.count, by: 4).map { (Int(pixels[$0]), Int(pixels[$0 + 1]), Int(pixels[$0 + 2])) }
        // Les plus vives d'abord, puis assez différentes les unes des autres.
        for c in candidates.sorted(by: { saturation($0) > saturation($1) }) {
            if picked.allSatisfy({ abs($0.0 - c.0) + abs($0.1 - c.1) + abs($0.2 - c.2) > 90 }) { picked.append(c) }
            if picked.count == 3 { break }
        }
        colors += picked.map { String(format: "#%02X%02X%02X", $0.0, $0.1, $0.2) }
        return colors
    }

    private static func saturation(_ c: (Int, Int, Int)) -> Int { max(c.0, c.1, c.2) - min(c.0, c.1, c.2) }

    /// La taille des lettres d'un texte, en proportion de la largeur de l'image : ni illisible, ni plus large que l'image.
    static let sizeRange = 0.03...0.3

    /// Une gamme toujours là, après le blanc, le noir et les couleurs de l'image.
    static let range = [
        "#F2E8DC", "#E8603A", "#F4A261", "#E9C46A", "#C1121F", "#E58FB8",
        "#9B5FD6", "#4F7CAC", "#2A9D8F", "#6B705C", "#8D6E63", "#5C5C5C",
    ]

    /// Les couleurs proposées : celles de l'image (s'il y en a), puis la gamme, sans doublon.
    static func colors(_ photo: [String]) -> [String] {
        var seen = Set<String>()
        return (photo + range).filter { seen.insert($0).inserted }
    }

    /// « #RRGGBB » d'une teinte (0…360) et d'une clarté (0…1), à saturation franche.
    static func hex(hue: Double, lightness: Double) -> String {
        let color = UIColor(hue: hue / 360, saturation: lightness > 0.85 ? 0.35 : 0.85, brightness: max(0.15, min(lightness * 1.1, 1)), alpha: 1)
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0
        color.getRed(&r, green: &g, blue: &b, alpha: nil)
        return String(format: "#%02X%02X%02X", Int(r * 255), Int(g * 255), Int(b * 255))
    }
}

/// Les couleurs d'un texte : une rangée qui défile, puis « Autre » qui ouvre une teinte et une clarté au choix.
struct StudioColorRow: View {
    let colors: [String]
    @Binding var selection: String
    let onPick: (String) -> Void
    @State private var isCustom = false
    @State private var hue = 20.0
    @State private var lightness = 0.8

    var body: some View {
        VStack(spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(colors, id: \.self) { hex in
                        Circle()
                            .fill(Color(dinizHexString: hex) ?? .white)
                            .frame(width: 28, height: 28)
                            .overlay(Circle().strokeBorder(.white.opacity(selection == hex ? 1 : 0.35), lineWidth: selection == hex ? 2.5 : 1))
                            .onTapGesture { isCustom = false; selection = hex; onPick(hex) }
                            .accessibilityLabel("Couleur \(hex)")
                            .accessibilityAddTraits(selection == hex ? [.isButton, .isSelected] : .isButton)
                    }
                    Circle()
                        .fill(AngularGradient(colors: [.red, .yellow, .green, .cyan, .blue, .purple, .red], center: .center))
                        .frame(width: 28, height: 28)
                        .overlay(Circle().strokeBorder(.white.opacity(isCustom ? 1 : 0.35), lineWidth: isCustom ? 2.5 : 1))
                        .onTapGesture { isCustom.toggle() }
                        .accessibilityLabel("Autre couleur")
                }
                .padding(.horizontal, DinizSpacing.lg)
            }
            if isCustom {
                VStack(spacing: 2) {
                    Slider(value: $hue, in: 0...360) { _ in pick() }
                        .tint(Color(hue: hue / 360, saturation: 0.85, brightness: 0.9))
                        .accessibilityLabel("Teinte")
                    Slider(value: $lightness, in: 0...1) { _ in pick() }
                        .tint(.white)
                        .accessibilityLabel("Clarté")
                }
                .padding(.horizontal, DinizSpacing.lg)
                .onChange(of: hue) { _, _ in pick() }
                .onChange(of: lightness) { _, _ in pick() }
            }
        }
    }

    private func pick() {
        let hex = StudioText.hex(hue: hue, lightness: lightness)
        selection = hex
        onPick(hex)
    }
}

/// Les textes sur l'aperçu, visibles dans tous les outils. Dans l'outil Texte, on les manipule au doigt comme dans
/// une story : glisser (repères au centre, corbeille en bas), pincer, tourner ; le texte choisi porte un cadre (tourner,
/// agrandir, retirer) ; le toucher encore le réécrit.
struct StudioTextCanvas: View {
    @Binding var texts: [TextLayer]
    /// Le rapport largeur / hauteur de l'image sur laquelle ils sont écrits.
    let contentAspect: Double
    let isEditing: Bool
    @Binding var selection: UUID?
    /// Montage : seulement les textes visibles à cet instant ; `nil` : tous.
    var time: Double?
    var snaps = true
    /// Vrai : l'image remplit son cadre (une vignette), les textes suivent la même coupe.
    var fills = false
    let onChange: () -> Void
    let onEdit: (UUID) -> Void
    /// Toucher l'image hors des textes : en écrire un nouveau à cet endroit (en proportion de l'image) ; `nil` : ce
    /// toucher désélectionne seulement.
    var onWriteAt: ((_ x: Double, _ y: Double) -> Void)?
    /// Comme dans une story : pas de cadre ni de poignées, toucher un texte le réécrit ; le pincer règle sa taille et
    /// son angle, le jeter dans la corbeille le retire.
    var isStory = false

    @State private var feedback = StudioDragFeedback()

    var body: some View {
        GeometryReader { geo in
            let rect = displayedRect(aspect: contentAspect, in: geo.size, fills: fills)
            ZStack {
                if isEditing, !isStory, selection != nil || onWriteAt != nil {
                    // Toucher à côté du texte choisi le désélectionne ; sinon, on écrit là où l'on a touché.
                    Color.clear.contentShape(Rectangle()).onTapGesture { location in
                        if selection != nil {
                            selection = nil
                        } else if let onWriteAt, rect.width > 0, rect.height > 0, rect.contains(location) {
                            onWriteAt(
                                min(max((location.x - rect.minX) / rect.width, 0.1), 0.9),
                                min(max((location.y - rect.minY) / rect.height, 0.08), 0.92)
                            )
                        }
                    }
                }
                ForEach(texts.filter { time == nil || $0.isVisible(at: time ?? 0) || selection == $0.id }) { layer in
                    if isEditing {
                        StudioManipulable(
                            placement: StudioPlacement(x: layer.x, y: layer.y, scale: layer.size, rotation: layer.rotation),
                            rect: rect, canvas: geo.size, isSelected: selection == layer.id,
                            scaleRange: isStory ? StudioText.sizeRange : 0.02...0.4, snaps: snaps,
                            showsFrame: !isStory, tapEdits: isStory, pinches: !isStory, feedback: $feedback,
                            onSelect: { selection = layer.id },
                            onTapSelected: {
                                selection = layer.id
                                onEdit(layer.id)
                            },
                            onCommit: { placed in place(layer.id, placed) },
                            onDelete: { remove(layer.id) }
                        ) { scale in
                            TextLayerView(layer: upright(layer, size: scale), width: rect.width)
                        }
                    } else {
                        TextLayerView(layer: layer, width: rect.width)
                            .position(x: rect.minX + layer.x * rect.width, y: rect.minY + layer.y * rect.height)
                            .allowsHitTesting(false)
                    }
                }
                StudioDragOverlay(feedback: feedback, rect: rect, canvas: geo.size)
            }
            .coordinateSpace(name: StudioCanvasSpace.name)
        }
    }

    private func upright(_ layer: TextLayer, size: Double) -> TextLayer {
        var shown = layer
        shown.size = size
        shown.rotation = 0
        return shown
    }

    private func place(_ id: UUID, _ placed: StudioPlacement) {
        guard let index = texts.firstIndex(where: { $0.id == id }) else { return }
        var moved = texts
        moved[index].x = placed.x
        moved[index].y = placed.y
        moved[index].size = placed.scale
        moved[index].rotation = placed.rotation
        texts = moved
        onChange()
    }

    private func remove(_ id: UUID) {
        texts = texts.filter { $0.id != id }
        if selection == id { selection = nil }
        onChange()
    }
}

/// Pincer à deux doigts n'importe où sur l'image : agrandir, réduire et tourner le texte choisi (le dernier touché ou
/// écrit), entre une taille minimale et une taille maximale. Comme dans une story : pas besoin de viser de petites
/// lettres. Les limites se disent en haut de l'image, avec un léger retour au doigt.
struct StudioTextPinch: ViewModifier {
    @Binding var texts: [TextLayer]
    @Binding var selection: UUID?
    let isEnabled: Bool
    let onEnd: () -> Void
    @State private var start: Start?
    @State private var limit: String?

    private struct Start {
        let id: UUID
        let size: Double
        let rotation: Double
    }

    func body(content: Content) -> some View {
        content
            .simultaneousGesture(pinch, including: isEnabled && !texts.isEmpty ? .all : .subviews)
            .overlay(alignment: .top) {
                if let limit {
                    Text(limit)
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                        .foregroundStyle(Color(dinizHex: 0x0A0A0B))
                        .padding(.horizontal, 10)
                        .frame(height: 24)
                        .background(Capsule().fill(.white))
                        .padding(.top, 10)
                        .allowsHitTesting(false)
                }
            }
            .sensoryFeedback(.impact(weight: .light), trigger: limit) { _, new in new != nil }
    }

    private var pinch: some Gesture {
        SimultaneousGesture(MagnifyGesture(), RotateGesture())
            .onChanged { value in
                guard let id = start?.id ?? selection ?? texts.last?.id,
                      let index = texts.firstIndex(where: { $0.id == id }) else { return }
                let from = start ?? Start(id: id, size: texts[index].size, rotation: texts[index].rotation)
                if start == nil {
                    start = from
                    selection = id
                }
                var layer = texts[index]
                if let magnify = value.first {
                    let range = StudioText.sizeRange
                    let wanted = from.size * magnify.magnification
                    layer.size = min(max(wanted, range.lowerBound), range.upperBound)
                    limit = wanted >= range.upperBound ? String(localized: "Taille maximale") : wanted <= range.lowerBound ? String(localized: "Taille minimale") : nil
                }
                if let turn = value.second { layer.rotation = Self.snapped(from.rotation + turn.rotation.degrees) }
                var changed = texts
                changed[index] = layer
                texts = changed
            }
            .onEnded { _ in
                guard start != nil else { return }
                start = nil
                limit = nil
                onEnd()
            }
    }

    /// L'angle, aimanté à l'horizontale et à la verticale.
    private static func snapped(_ degrees: Double) -> Double {
        var value = degrees.truncatingRemainder(dividingBy: 360)
        if value > 180 { value -= 360 }
        if value < -180 { value += 360 }
        return [-180.0, -90, 0, 90, 180].first { abs(value - $0) < 4 } ?? value
    }
}

/// Le bas de l'outil Texte : ajouter, puis pour le texte choisi sa police, son fond, sa couleur, sa durée.
struct StudioTextPanel: View {
    @Binding var texts: [TextLayer]
    /// Combien de temps peut durer un texte.
    let span: Double
    /// Blanc, noir, puis les couleurs de l'image.
    let palette: [String]
    /// « ta photo », « ta vidéo », « ton montage ».
    let subject: String
    @Binding var selection: UUID?
    var showsDuration = true
    let onChange: () -> Void
    let onAdd: () -> Void

    private var index: Int? { selection.flatMap { id in texts.firstIndex { $0.id == id } } }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let index {
                let layer = texts[index]
                StudioFontRow(font: layer.fontKey) { font in
                    change(index) {
                        $0.font = font
                        if !$0.hasBackground { $0.style = font == .titre ? .titre : .simple }
                    }
                }
                .padding(.horizontal, -DinizSpacing.lg)
                HStack(spacing: 8) {
                    chip(String(localized: "Fond"), isOn: layer.hasBackground) {
                        change(index) { $0.style = $0.hasBackground ? ($0.fontKey == .titre ? .titre : .simple) : .bandeau }
                    }
                    ForEach(TextLayer.Align.allCases, id: \.self) { align in
                        Image(systemName: StudioTextEditor.symbol(align))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(layer.align == align ? Color(dinizHex: 0x0A0A0B) : .white)
                            .frame(width: 34, height: 30)
                            .background(Capsule().fill(layer.align == align ? Color.white : Color.white.opacity(0.12)))
                            .onTapGesture { change(index) { $0.align = align } }
                            .accessibilityLabel(StudioTextEditor.label(align))
                    }
                    Spacer()
                    Button { remove(index) } label: {
                        Image(systemName: "trash").font(.system(size: 15)).frame(width: 36, height: 36)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Retirer ce texte")
                }
                StudioColorRow(
                    colors: StudioText.colors(palette),
                    selection: Binding(get: { layer.color }, set: { _ in }),
                    onPick: { hex in change(index) { $0.color = hex } }
                )
                .padding(.horizontal, -DinizSpacing.lg)
                if showsDuration { duration(index, layer) }
            } else {
                StudioAction(title: texts.isEmpty ? String(localized: "Écrire sur \(subject)") : String(localized: "Écrire un autre texte"), systemImage: "textformat", isPrimary: true, action: onAdd)
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
    }

    /// Tout du long, ou de tel instant à tel autre.
    @ViewBuilder
    private func duration(_ index: Int, _ layer: TextLayer) -> some View {
        HStack(spacing: 8) {
            chip(String(localized: "Tout du long"), isOn: layer.isLasting) { change(index) { $0.start = 0; $0.end = 0 } }
            chip(String(localized: "Un moment"), isOn: !layer.isLasting) {
                if layer.isLasting { change(index) { $0.start = 0; $0.end = min(3, span) } }
            }
            Spacer()
            if !layer.isLasting {
                Text("\(seconds(layer.start)) → \(seconds(layer.end > 0 ? layer.end : span))")
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            }
        }
        if !layer.isLasting {
            VStack(spacing: 4) {
                slider(String(localized: "Apparaît"), value: layer.start, range: 0...max(span - 0.2, 0.1)) { value in
                    change(index) { $0.start = value; if $0.end > 0, $0.end < value + 0.2 { $0.end = min(value + 0.2, span) } }
                }
                slider(String(localized: "Disparaît"), value: layer.end > 0 ? layer.end : span, range: 0.2...span) { value in
                    change(index) { $0.end = max(value, $0.start + 0.2) }
                }
            }
        }
    }

    private func slider(_ title: String, value: Double, range: ClosedRange<Double>, set: @escaping (Double) -> Void) -> some View {
        HStack {
            Text(title).font(DinizFont.interface(DinizFontSize.caption))
                .lineLimit(1).minimumScaleFactor(0.6).frame(width: 64, alignment: .leading)
            Slider(value: Binding(get: { value }, set: { set(($0 * 10).rounded() / 10) }), in: range)
                .tint(.white)
        }
        .foregroundStyle(.white.opacity(0.75))
    }

    private func chip(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
            .padding(.horizontal, 12)
            .frame(height: 30)
            .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.12)))
            .onTapGesture(perform: action)
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    private func seconds(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(1))) + " s"
    }

    private func change(_ index: Int, _ edit: (inout TextLayer) -> Void) {
        var changed = texts
        edit(&changed[index])
        texts = changed
        onChange()
    }

    private func remove(_ index: Int) {
        var changed = texts
        changed.remove(at: index)
        texts = changed
        selection = nil
        onChange()
    }
}

/// Les polices, chacune écrite dans sa police : une rangée qui défile.
struct StudioFontRow: View {
    let font: TextLayer.Font
    let onPick: (TextLayer.Font) -> Void

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(TextLayer.Font.choices) { option in
                        let isOn = option == font
                        Text(option.label)
                            .font(TextLayerView.font(option, size: 15))
                            .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
                            .padding(.horizontal, 14)
                            .frame(height: 34)
                            .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.14)))
                            .onTapGesture { onPick(option) }
                            .id(option)
                            .accessibilityLabel("Police \(option.label)")
                            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
                    }
                }
                .padding(.horizontal, DinizSpacing.lg)
            }
            .onAppear { proxy.scrollTo(font, anchor: .center) }
        }
    }
}

/// Écrire ou réécrire un texte, comme dans une story : la photo floutée derrière, le texte au milieu tel qu'il sera.
/// Une seule rangée au-dessus du clavier : Police · Couleur · Fond. La taille et l'angle se règlent ensuite au doigt sur
/// la photo. Un glissé vers le bas referme le clavier ; « Annuler » ne change rien. Présenté en plein écran (sa barre ne
/// bouge jamais avec le clavier).
struct StudioTextEditor: View {
    struct Result {
        let text: String
        let style: TextLayer.Style
        let color: String
        let font: TextLayer.Font
        let align: TextLayer.Align
        let size: Double
    }

    /// Ce qui se règle au-dessus du clavier.
    enum Setting: String, CaseIterable {
        case font = "Police", color = "Couleur", background = "Fond"

        /// Le libellé affiché, dans la langue de l'app (la valeur brute reste l'identifiant).
        var label: String {
            switch self {
            case .font: String(localized: "Police")
            case .color: String(localized: "Couleur")
            case .background: String(localized: "Fond")
            }
        }
    }

    let palette: [String]
    /// La photo, floutée et assombrie derrière l'écriture (comme dans une story) ; l'écran d'en dessous ne se voit plus.
    let backdrop: UIImage?
    /// `nil` : annulé, rien ne change.
    let onDone: (Result?) -> Void
    /// L'alignement et la taille restent ceux du texte : la taille se règle en pinçant, sur la photo.
    private let align: TextLayer.Align
    private let size: Double
    @State private var text: String
    @State private var font: TextLayer.Font
    @State private var hasBackground: Bool
    @State private var color: String
    @State private var setting = Setting.font
    @FocusState private var focused: Bool

    init(layer: TextLayer, palette: [String], backdrop: UIImage? = nil, onDone: @escaping (Result?) -> Void) {
        self.palette = palette
        self.backdrop = backdrop
        self.onDone = onDone
        align = layer.align
        size = layer.size
        _text = State(initialValue: layer.text)
        _font = State(initialValue: layer.fontKey)
        _hasBackground = State(initialValue: layer.hasBackground)
        _color = State(initialValue: layer.color)
    }

    /// Un fond opaque : la photo floutée et assombrie, ou un noir profond.
    private var background: some View {
        ZStack {
            Color(dinizHex: 0x0A0A0B)
            if let backdrop {
                Color.clear
                    .overlay { Image(uiImage: backdrop).resizable().scaledToFill() }
                    .clipped()
                    .blur(radius: 28)
                    .opacity(0.9)
                Color.black.opacity(0.55)
            }
        }
    }

    static func symbol(_ align: TextLayer.Align) -> String {
        switch align {
        case .center: "text.aligncenter"
        case .left: "text.alignleft"
        case .right: "text.alignright"
        }
    }

    static func label(_ align: TextLayer.Align) -> String {
        switch align {
        case .center: String(localized: "Centré")
        case .left: String(localized: "À gauche")
        case .right: String(localized: "À droite")
        }
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                background
                    .ignoresSafeArea()
                    .onTapGesture { focused = false }
                VStack(spacing: 0) {
                    HStack {
                        StudioBarWord(title: String(localized: "Annuler"), alignment: .leading) { onDone(nil) }
                        Spacer()
                        StudioBarWord(title: "OK", isBold: true, alignment: .trailing) { done() }
                    }
                    .padding(.horizontal, DinizSpacing.lg)
                    .frame(height: 52)
                    // Le texte au milieu, dans un défilement : un glissé vers le bas referme le clavier.
                    ScrollView {
                        VStack {
                            Spacer(minLength: 0)
                            field(width: geo.size.width)
                            Spacer(minLength: 0)
                        }
                        .frame(maxWidth: .infinity, alignment: .center)
                        .frame(minHeight: max(geo.size.height * 0.4, 200))
                    }
                    .scrollDismissesKeyboard(.interactively)
                    .scrollBounceBehavior(.always)
                    settings
                }
            }
        }
        .foregroundStyle(.white)
        .onAppear { focused = true }
    }

    private func field(width: CGFloat) -> some View {
        let ink = Color(dinizHexString: color) ?? .white
        let points = min(max(size * width, 18), 72)
        let shown = hasBackground ? TextLayerView.readable(on: color) : ink
        return TextField("Écris ici", text: $text, axis: .vertical)
            .font(TextLayerView.font(font, size: points))
            .multilineTextAlignment(TextLayerView.alignment(align))
            .foregroundStyle(shown)
            .tint(shown)
            .focused($focused)
            .padding(.horizontal, hasBackground ? points * 0.45 : 0)
            .padding(.vertical, hasBackground ? points * 0.3 : 0)
            .background { if hasBackground { RoundedRectangle(cornerRadius: points * 0.3).fill(ink) } }
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity)
            .padding(.horizontal, DinizSpacing.lg)
            .accessibilityLabel("Ton texte")
    }

    /// Au-dessus du clavier : le réglage choisi, puis Police · Couleur · Fond.
    private var settings: some View {
        VStack(spacing: 4) {
            Group {
                switch setting {
                case .font:
                    StudioFontRow(font: font) { font = $0 }
                case .color:
                    StudioColorRow(colors: StudioText.colors(palette), selection: $color, onPick: { _ in })
                case .background:
                    HStack(spacing: 8) {
                        backgroundChoice(String(localized: "Sans fond"), isOn: !hasBackground) { hasBackground = false }
                        backgroundChoice(String(localized: "Fond plein"), isOn: hasBackground) { hasBackground = true }
                        Spacer()
                    }
                    .padding(.horizontal, DinizSpacing.lg)
                }
            }
            .frame(minHeight: 34)
            StudioWords(options: Setting.allCases, selection: $setting, label: \.label, size: DinizFontSize.body, underlineRow: false)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, DinizSpacing.lg)
        }
        .padding(.bottom, DinizSpacing.xs)
    }

    private func backgroundChoice(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Text(title)
            .font(DinizFont.interface(15, weight: .semibold))
            .foregroundStyle(isOn ? Color(dinizHex: 0x0A0A0B) : .white)
            .padding(.horizontal, 14)
            .frame(height: 34)
            .background(Capsule().fill(isOn ? Color.white : Color.white.opacity(0.14)))
            .contentShape(Capsule())
            .onTapGesture(perform: action)
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    private func done() {
        let style: TextLayer.Style = hasBackground ? .bandeau : (font == .titre ? .titre : .simple)
        onDone(Result(text: text, style: style, color: color, font: font, align: align, size: size))
    }
}

/// « Aa » sur l'aperçu, à côté de la note : écrire un nouveau texte, au milieu.
struct StudioTextButton: View {
    let action: () -> Void

    var body: some View {
        Text("Aa")
            .font(DinizFont.interface(14, weight: .bold))
            .foregroundStyle(.white)
            .frame(width: 34, height: 34)
            .background(Circle().fill(.black.opacity(0.45)))
            .frame(width: 44, height: 44)
            .contentShape(Rectangle())
            .onTapGesture(perform: action)
            .accessibilityLabel("Écrire un texte")
            .accessibilityAddTraits(.isButton)
    }
}

extension View {
    /// Présente l'écran d'écriture en plein écran, sans glissement, sur l'image qui reste visible derrière.
    func studioTextEditor<Item: Identifiable>(
        item: Binding<Item?>, @ViewBuilder content: @escaping (Item) -> StudioTextEditor
    ) -> some View {
        fullScreenCover(item: item) { value in
            content(value).presentationBackground(.clear)
        }
    }
}

/// Ouvre ou ferme l'écran d'écriture sans animation de glissement.
@MainActor
func withoutSlide(_ change: () -> Void) {
    var transaction = Transaction()
    transaction.disablesAnimations = true
    withTransaction(transaction, change)
}
