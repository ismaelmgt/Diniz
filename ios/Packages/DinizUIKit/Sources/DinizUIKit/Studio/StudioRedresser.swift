import DinizDomain
import SwiftUI
import Vision

/// Redresser une œuvre photographiée (C7) : l'image d'origine en entier, le contour de l'œuvre et ses 4 coins, trouvés
/// tout seuls puis ajustables au doigt ; en bas à droite, l'œuvre ramenée à plat (« Après »). Les coins sont gardés en
/// proportions de l'image d'origine, haut-gauche, haut-droit, bas-droit, bas-gauche : le serveur fait le même calcul.
struct StudioRedresser: View {
    let item: StudioItem
    let filters: [FilterPreset]
    /// La toile seule (le contour intérieur) ou avec son cadre (le contour extérieur).
    @Binding var frame: Bool
    let onChange: () -> Void
    @State private var found: [[Double]] = []
    /// Rien trouvé dans la photo : un contour à placer au doigt, montré sans rien changer à l'image tant qu'on n'y
    /// touche pas.
    @State private var proposal: [Double] = []
    @State private var after: UIImage?
    @State private var dragging: Int?

    private var corners: [Double] { item.edit.corners.count == 8 ? item.edit.corners : proposal }

    var body: some View {
        GeometryReader { geo in
            let image = item.preview ?? UIImage()
            let fit = Self.fitted(image.size, in: geo.size)
            ZStack(alignment: .topLeading) {
                Image(uiImage: image).resizable().frame(width: fit.width, height: fit.height).position(x: fit.midX, y: fit.midY)
                if corners.count == 8 {
                    outline(in: fit)
                    ForEach(0..<4, id: \.self) { index in handle(index, in: fit) }
                }
                Text(found.isEmpty ? String(localized: "Place les coins de l'œuvre au doigt") : String(localized: "Coins trouvés tout seuls · ajuste-les au doigt"))
                    .font(DinizFont.interface(DinizFontSize.label + 1))
                    .padding(.horizontal, 10).padding(.vertical, 4)
                    .background(Capsule().fill(.black.opacity(0.55)))
                    .padding(12)
                if let after {
                    VStack(alignment: .trailing, spacing: 4) {
                        Text("Après").font(DinizFont.interface(DinizFontSize.label)).shadow(radius: 2)
                        Image(uiImage: after).resizable().scaledToFit().frame(maxWidth: 84, maxHeight: 105)
                            .overlay(Rectangle().stroke(Color(dinizHex: 0x0A0A0B), lineWidth: 2))
                            .shadow(color: .black.opacity(0.5), radius: 8, y: 6)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                    .padding(12)
                    .allowsHitTesting(false)
                }
            }
        }
        .background(Color(dinizHex: 0x2F2C29))
        .task(id: item.id) { await detect() }
        .onChange(of: frame) { _, _ in pickContour() }
        .task(id: item.edit.corners) { refreshAfter() }
    }

    private func outline(in fit: CGRect) -> some View {
        Path { path in
            let points = (0..<4).map { point($0, in: fit) }
            path.move(to: points[0])
            for p in points.dropFirst() { path.addLine(to: p) }
            path.closeSubpath()
        }
        .stroke(.white, lineWidth: 1.5)
        .allowsHitTesting(false)
    }

    private func handle(_ index: Int, in fit: CGRect) -> some View {
        Circle()
            .fill(.white.opacity(0.18))
            .overlay(Circle().stroke(.white, lineWidth: 2))
            .overlay(Circle().fill(.white).frame(width: 5, height: 5))
            .frame(width: 22, height: 22)
            .frame(width: 44, height: 44)
            .contentShape(Rectangle())
            .position(point(index, in: fit))
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        dragging = index
                        var corners = self.corners
                        guard corners.count == 8 else { return }
                        corners[index * 2] = min(max((drag.location.x - fit.minX) / fit.width, 0), 1)
                        corners[index * 2 + 1] = min(max((drag.location.y - fit.minY) / fit.height, 0), 1)
                        item.edit.corners = corners
                    }
                    .onEnded { _ in
                        dragging = nil
                        onChange()
                    }
            )
            .accessibilityLabel(String(localized: "Coin \(index + 1) de l'œuvre"))
    }

    private func point(_ index: Int, in fit: CGRect) -> CGPoint {
        CGPoint(x: fit.minX + corners[index * 2] * fit.width, y: fit.minY + corners[index * 2 + 1] * fit.height)
    }

    /// Les contours trouvés dans la photo, du plus grand (avec le cadre) au plus petit (la toile seule).
    private func detect() async {
        guard let cg = item.preview?.cgImage else { return }
        // Les contours, convertis en proportions dès la tâche de fond (Vision compte depuis le bas ; DINIZ, depuis le haut).
        found = await Task.detached { () -> [[Double]] in
            let request = VNDetectRectanglesRequest()
            request.maximumObservations = 4
            request.minimumSize = 0.2
            request.minimumAspectRatio = 0.2
            request.quadratureTolerance = 30
            request.minimumConfidence = 0.5
            try? VNImageRequestHandler(cgImage: cg, orientation: .up).perform([request])
            return (request.results ?? [])
                .sorted { $0.boundingBox.width * $0.boundingBox.height > $1.boundingBox.width * $1.boundingBox.height }
                .map { o in [o.topLeft, o.topRight, o.bottomRight, o.bottomLeft].flatMap { [Double($0.x), 1 - Double($0.y)] } }
        }.value
        if item.edit.corners.isEmpty || found.isEmpty { pickContour() }
        refreshAfter()
    }

    private func pickContour() {
        guard !found.isEmpty else {
            // Rien de trouvé : un cadre un peu en retrait des bords, à placer au doigt. Ouvrir l'outil ne coupe rien.
            proposal = [0.1, 0.1, 0.9, 0.1, 0.9, 0.9, 0.1, 0.9]
            return
        }
        item.edit.corners = frame ? found[0] : found[found.count - 1]
        onChange()
    }

    private func refreshAfter() {
        guard dragging == nil, let image = item.preview, item.edit.corners.count == 8 else {
            if item.edit.corners.isEmpty { after = nil }
            return
        }
        var flat = MediaEdit()
        flat.corners = item.edit.corners
        flat.neutral = item.edit.neutral
        after = StudioLook.render(image, edit: flat, aspect: .original, filters: filters, maxSide: 400)
    }

    private static func fitted(_ size: CGSize, in box: CGSize) -> CGRect {
        guard size.width > 0, size.height > 0 else { return CGRect(origin: .zero, size: box) }
        let scale = min(box.width / size.width, box.height / size.height)
        let w = size.width * scale, h = size.height * scale
        return CGRect(x: (box.width - w) / 2, y: (box.height - h) / 2, width: w, height: h)
    }
}
