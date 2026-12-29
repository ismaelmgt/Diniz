import DinizDomain
import SwiftUI

/// Un texte écrit par-dessus une image, à la taille de l'image affichée : les mêmes proportions que le rendu du serveur
/// (taille des lettres en proportion de la largeur, centre en proportion du cadre), pour que l'aperçu et l'œuvre
/// publiée se ressemblent.
struct TextLayerView: View {
    let layer: TextLayer
    /// La largeur de l'image affichée.
    let width: CGFloat

    private var fontSize: CGFloat { max(8, layer.size * width) }

    var body: some View {
        let ink = Color(dinizHexString: layer.color) ?? .white
        Text(layer.text)
            .font(Self.font(layer.fontKey, size: fontSize))
            .multilineTextAlignment(Self.alignment(layer.align))
            .lineSpacing(fontSize * 0.2)
            .foregroundStyle(layer.style == .bandeau ? Self.readable(on: layer.color) : ink)
            .padding(.horizontal, fontSize * (layer.style == .bandeau ? 0.45 : 0.15))
            .padding(.vertical, fontSize * (layer.style == .bandeau ? 0.3 : 0.1))
            .background {
                if layer.style == .bandeau { RoundedRectangle(cornerRadius: fontSize * 0.3).fill(ink) }
            }
            .rotationEffect(.degrees(layer.rotation))
            .fixedSize()
            .accessibilityLabel(layer.text)
    }

    /// Les mêmes fichiers de police que le serveur, pour que l'aperçu et l'œuvre publiée se ressemblent.
    static func font(_ font: TextLayer.Font, size: CGFloat) -> Font {
        switch font {
        case .titre: DinizFont.oeuvre(size)
        case .auto, .simple: DinizFont.interface(size, weight: .semibold)
        case .machine: .custom("IBMPlexMono-Medium", size: size)
        case .affiche: .custom("Anton-Regular", size: size)
        case .manuscrit: .custom("Caveat-Bold", size: size)
        case .elegant: .custom("PlayfairDisplay-SemiBold", size: size)
        case .arrondi: .custom("Nunito-ExtraBold", size: size)
        }
    }

    static func alignment(_ align: TextLayer.Align) -> TextAlignment {
        switch align {
        case .center: .center
        case .left: .leading
        case .right: .trailing
        }
    }

    /// Le noir ou le blanc, le plus lisible sur ce fond (la même règle que le serveur).
    static func readable(on hex: String) -> Color {
        let digits = hex.hasPrefix("#") ? String(hex.dropFirst()) : hex
        guard digits.count == 6, let value = Int(digits, radix: 16) else { return .white }
        let r = Double((value >> 16) & 0xFF), g = Double((value >> 8) & 0xFF), b = Double(value & 0xFF)
        return 0.299 * r + 0.587 * g + 0.114 * b > 150 ? Color(dinizHex: 0x0A0A0B) : .white
    }
}

/// Le cadre où l'image est dessinée dans une boîte : entière (`fills` faux) ou remplissant la boîte (`fills` vrai).
func displayedRect(aspect: Double, in box: CGSize, fills: Bool) -> CGRect {
    guard aspect > 0, box.width > 0, box.height > 0 else { return CGRect(origin: .zero, size: box) }
    let boxAspect = box.width / box.height
    let widthLed = fills ? aspect < boxAspect : aspect > boxAspect
    let size = widthLed ? CGSize(width: box.width, height: box.width / aspect) : CGSize(width: box.height * aspect, height: box.height)
    return CGRect(x: (box.width - size.width) / 2, y: (box.height - size.height) / 2, width: size.width, height: size.height)
}

/// Les textes d'une photo qui n'apparaissent qu'un temps : dessinés pendant qu'on la regarde, chacun à son moment
/// (le temps compte depuis que la photo est à l'écran).
struct TimedTextsOverlay: View {
    let texts: [TextLayer]
    let aspect: Double
    let fills: Bool
    let isActive: Bool
    @State private var shownSince = Date()

    var body: some View {
        GeometryReader { geo in
            let rect = displayedRect(aspect: aspect, in: geo.size, fills: fills)
            TimelineView(.periodic(from: .now, by: 0.1)) { context in
                let elapsed = isActive ? context.date.timeIntervalSince(shownSince) : -1
                ZStack {
                    ForEach(texts) { layer in
                        if layer.isVisible(at: elapsed) {
                            TextLayerView(layer: layer, width: rect.width)
                                .position(x: rect.minX + layer.x * rect.width, y: rect.minY + layer.y * rect.height)
                                .transition(.opacity)
                        }
                    }
                }
                .animation(.easeOut(duration: 0.2), value: texts.map { $0.isVisible(at: elapsed) })
            }
        }
        .allowsHitTesting(false)
        .onChange(of: isActive, initial: true) { _, active in if active { shownSince = Date() } }
    }
}
