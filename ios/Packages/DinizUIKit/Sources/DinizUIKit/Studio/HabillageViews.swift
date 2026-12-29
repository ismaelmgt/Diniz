import DinizDomain
import SwiftUI

/// Un morceau publié seul, habillé : dessiné par l'app de qui écoute (net à toutes les tailles, rien n'est figé).
public struct HabillageView: View {
    let habillage: Habillage
    let cover: UIImage?
    let coverURL: URL?
    let title: String
    let isPlaying: Bool

    public init(habillage: Habillage, cover: UIImage? = nil, coverURL: URL?, title: String, isPlaying: Bool) {
        self.habillage = habillage
        self.cover = cover
        self.coverURL = coverURL
        self.title = title
        self.isPlaying = isPlaying
    }

    public var body: some View {
        switch habillage {
        case .platine: TurntableView(cover: cover, coverURL: coverURL, title: title, isSpinning: isPlaying)
        case .magneto: ReelToReelView(cover: cover, coverURL: coverURL, title: title, isSpinning: isPlaying)
        case .pochette: SleeveView(cover: cover, coverURL: coverURL, title: title, isSpinning: isPlaying)
        case .onde: WaveView(cover: cover, coverURL: coverURL, isPlaying: isPlaying)
        }
    }
}

/// La photo d'un morceau : l'image choisie, sinon celle du serveur (sa photo ou l'étiquette à son titre), sinon le titre ;
/// sans titre encore, une pochette nue (un rond découpé, comme les pochettes de disque sans illustration).
struct HabillageCover: View {
    let cover: UIImage?
    let coverURL: URL?
    let title: String

    var body: some View {
        ZStack {
            Color(dinizHex: 0x15110E)
            if let cover {
                // La photo remplit le cadre qu'on lui donne, sans jamais en déborder (une photo en hauteur dépassait).
                Color.clear
                    .overlay { Image(uiImage: cover).resizable().scaledToFill() }
                    .clipped()
            } else if let coverURL {
                Color.clear
                    .overlay { DinizCachedImage(url: coverURL, fills: true) }
                    .clipped()
            } else if let first = title.components(separatedBy: "\n").first, !first.trimmingCharacters(in: .whitespaces).isEmpty {
                Text(first)
                    .font(DinizFont.oeuvre(14))
                    .foregroundStyle(Color(dinizHex: 0xF2E8DC))
                    .multilineTextAlignment(.center)
                    .minimumScaleFactor(0.4)
                    .padding(8)
            } else {
                GeometryReader { geo in
                    let side = min(geo.size.width, geo.size.height)
                    Circle()
                        .strokeBorder(.white.opacity(0.14), lineWidth: max(side * 0.012, 0.6))
                        .frame(width: side * 0.36, height: side * 0.36)
                        .overlay(Circle().fill(.white.opacity(0.1)).frame(width: side * 0.04, height: side * 0.04))
                        .frame(width: geo.size.width, height: geo.size.height)
                }
            }
        }
    }
}

/// L'angle d'un disque qui tourne à 33 tours (un tour en 1,8 s), figé quand il s'arrête.
private struct Spin<Content: View>: View {
    let isSpinning: Bool
    let period: Double
    @ViewBuilder let content: (Angle) -> Content

    var body: some View {
        TimelineView(.animation(paused: !isSpinning)) { context in
            let t = context.date.timeIntervalSinceReferenceDate
            content(.degrees((t.truncatingRemainder(dividingBy: period)) / period * 360))
        }
    }
}

// MARK: - Le tourne-disque

/// Le tourne-disque validé : socle mat, plateau d'aluminium brossé et ses points stroboscopiques, vinyle aux sillons
/// fins, la photo en étiquette au centre (elle tourne avec le disque), bras droit, tête dans son axe, contrepoids.
public struct TurntableView: View {
    let cover: UIImage?
    var coverURL: URL? = nil
    let title: String
    let isSpinning: Bool

    public init(cover: UIImage?, coverURL: URL? = nil, title: String, isSpinning: Bool) {
        self.cover = cover
        self.coverURL = coverURL
        self.title = title
        self.isSpinning = isSpinning
    }

    public var body: some View {
        GeometryReader { geo in
            let w = min(geo.size.width, geo.size.height / 0.76)
            deck(w)
                .frame(width: w, height: w * 0.76)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .aspectRatio(1 / 0.76, contentMode: .fit)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(isSpinning ? "Tourne-disque, le disque tourne" : "Tourne-disque")
    }

    private func deck(_ w: CGFloat) -> some View {
        let h = w * 0.76
        let s = w / 600
        let cx = w * 0.405, cy = h * 0.5
        let r = h * 0.445, rm = r * 0.965, rv = r * 0.945, rl = rv * 0.36
        return ZStack(alignment: .topLeading) {
            // Le socle
            RoundedRectangle(cornerRadius: 0.034 * w)
                .fill(RadialGradient(colors: [Color(dinizHex: 0x1E1E21), Color(dinizHex: 0x131315), Color(dinizHex: 0x0B0B0C)], center: UnitPoint(x: 0.3, y: 0.2), startRadius: 0, endRadius: w * 0.9))
                .overlay(RoundedRectangle(cornerRadius: 0.034 * w).fill(LinearGradient(colors: [.white.opacity(0.07), .clear], startPoint: .topLeading, endPoint: UnitPoint(x: 0.3, y: 0.3))))
                .overlay(RoundedRectangle(cornerRadius: 0.034 * w).strokeBorder(.white.opacity(0.08), lineWidth: 1))
                .shadow(color: .black.opacity(0.6), radius: 0.05 * w, y: 0.04 * w)
            // L'ombre du plateau, le plateau d'aluminium et ses points
            Circle().fill(RadialGradient(colors: [.black.opacity(0.65), .clear], center: .center, startRadius: r * 0.75, endRadius: r * 1.08))
                .frame(width: 2.16 * r, height: 2.16 * r).position(x: cx + 0.02 * r, y: cy + 0.04 * r)
            Circle().fill(AngularGradient(colors: [0x84868B, 0xE9EAEC, 0x9C9EA3, 0xF3F3F5, 0x7D7F84, 0xD9DADD, 0x888A8F, 0xEEF0F2, 0x84868B].map { Color(dinizHex: $0) }, center: .center))
                .overlay(Circle().strokeBorder(.white.opacity(0.35), lineWidth: max(s, 0.5)))
                .frame(width: 2 * r, height: 2 * r).position(x: cx, y: cy)
            Canvas { context, _ in
                for k in 0..<120 {
                    let a = Double(k) * 2 * .pi / 120
                    let d = r - 3.2 * s, dot = (k % 2 == 0 ? 0.8 : 1.1) * s
                    let p = CGPoint(x: cx + d * cos(a), y: cy + d * sin(a))
                    context.fill(Path(ellipseIn: CGRect(x: p.x - dot, y: p.y - dot, width: 2 * dot, height: 2 * dot)), with: .color(Color(dinizHex: 0x141416).opacity(0.55)))
                }
            }
            .frame(width: w, height: h)
            Circle().fill(Color(dinizHex: 0x0E0E0F)).frame(width: 2 * rm, height: 2 * rm).position(x: cx, y: cy)
            // Le vinyle et son étiquette : ils tournent ensemble
            Spin(isSpinning: isSpinning, period: 1.8) { angle in
                ZStack {
                    Vinyl(rv: rv, rl: rl, s: s)
                    HabillageCover(cover: cover, coverURL: coverURL, title: title)
                        .frame(width: 2 * rl, height: 2 * rl)
                        .clipShape(Circle())
                        .overlay(Circle().inset(by: rl * 0.12).stroke(.white.opacity(0.18), lineWidth: max(0.6 * s, 0.4)))
                        .overlay(Circle().fill(RadialGradient(colors: [.white.opacity(0.16), .clear], center: UnitPoint(x: 0.35, y: 0.3), startRadius: 0, endRadius: rl)))
                        .overlay(Circle().stroke(.black.opacity(0.6), lineWidth: max(1.2 * s, 0.5)))
                }
                .frame(width: 2 * rv, height: 2 * rv)
                .rotationEffect(angle)
            }
            .frame(width: 2 * rv, height: 2 * rv).position(x: cx, y: cy)
            // Le reflet ne tourne pas
            Circle()
                .fill(AngularGradient(stops: [
                    .init(color: .clear, location: 0), .init(color: .white.opacity(0.16), location: 0.044), .init(color: .white.opacity(0.03), location: 0.094),
                    .init(color: .clear, location: 0.139), .init(color: .clear, location: 0.5), .init(color: .white.opacity(0.11), location: 0.544),
                    .init(color: .white.opacity(0.02), location: 0.594), .init(color: .clear, location: 0.639), .init(color: .clear, location: 1),
                ], center: .center, angle: .degrees(300)))
                .mask(Circle().strokeBorder(lineWidth: rv - rl * 1.3).frame(width: 2 * rv, height: 2 * rv))
                .blur(radius: 0.8 * s)
                .frame(width: 2 * rv, height: 2 * rv).position(x: cx, y: cy)
                .allowsHitTesting(false)
            // L'axe
            Circle().fill(RadialGradient(colors: [.white, Color(dinizHex: 0xA5A7AC), Color(dinizHex: 0x4F5156)], center: UnitPoint(x: 0.35, y: 0.3), startRadius: 0, endRadius: 4 * s))
                .frame(width: 8 * s, height: 8 * s).position(x: cx, y: cy)
            // Le bras
            TonearmView(w: w, h: h, cx: cx, cy: cy, rv: rv)
            // Les repères discrets
            HStack(spacing: 10 * s) {
                Circle().fill(RadialGradient(colors: [Color(dinizHex: 0x3A3A3E), Color(dinizHex: 0x141416)], center: UnitPoint(x: 0.35, y: 0.3), startRadius: 0, endRadius: 8 * s))
                    .overlay(Circle().strokeBorder(.white.opacity(0.12), lineWidth: s))
                    .frame(width: 16 * s, height: 16 * s)
                Text("33 ").font(.custom(DinizFontFamily.ui, size: 10.5 * s)).foregroundStyle(.white.opacity(0.5))
                    + Text("· 45").font(.custom(DinizFontFamily.ui, size: 10.5 * s)).foregroundStyle(.white.opacity(0.22))
            }
            .position(x: 0.045 * w + 40 * s, y: h - 0.05 * h - 8 * s)
            Circle().fill(Color(dinizHex: 0xF6F6F7)).frame(width: 5 * s, height: 5 * s)
                .shadow(color: .white.opacity(0.8), radius: 4 * s)
                .position(x: w - 0.06 * w - 2.5 * s, y: h - 0.065 * h - 2.5 * s)
        }
    }
}

/// Le vinyle : sillons fins, plage d'entrée au bord, plage de sortie près de l'étiquette, deux séparations de morceaux.
private struct Vinyl: View {
    let rv: CGFloat
    let rl: CGFloat
    let s: CGFloat

    var body: some View {
        Canvas { context, size in
            let c = CGPoint(x: size.width / 2, y: size.height / 2)
            func ring(_ radius: CGFloat, _ width: CGFloat, _ color: Color) {
                context.stroke(Path(ellipseIn: CGRect(x: c.x - radius, y: c.y - radius, width: 2 * radius, height: 2 * radius)), with: .color(color), lineWidth: width)
            }
            context.fill(Path(ellipseIn: CGRect(origin: .zero, size: size)), with: .color(Color(dinizHex: 0x0A0A0B)))
            let step = max(1.5 * s, 1.1)
            var radius = rl * 1.32
            while radius < rv - 7 * s {
                ring(radius, max(0.45 * s, 0.35), .white.opacity(0.045))
                radius += step
            }
            ring(rv - 3.5 * s, 7 * s, Color(dinizHex: 0x0D0D0E))
            ring(rl * 1.16, rl * 0.32, Color(dinizHex: 0x0E0E0F))
            ring(rv * 0.80, 1.6 * s, .white.opacity(0.05))
            ring(rv * 0.63, 1.6 * s, .white.opacity(0.05))
            ring(rv - 0.4 * s, 0.8 * s, .white.opacity(0.06))
        }
        .frame(width: 2 * rv, height: 2 * rv)
    }
}

/// Le bras, droit d'un seul trait : roulement, contrepoids dans son axe, tube effilé, tête dans le prolongement du tube,
/// la pointe discrète posée vers 5 h aux quatre cinquièmes du rayon.
private struct TonearmView: View {
    let w: CGFloat
    let h: CGFloat
    let cx: CGFloat
    let cy: CGFloat
    let rv: CGFloat

    var body: some View {
        let s = w / 600
        let px = w * 0.835, py = h * 0.2
        let sx = cx + rv * 0.8 * cos(56 * .pi / 180), sy = cy + rv * 0.8 * sin(56 * .pi / 180)
        let ang = atan2(sy - py, sx - px)
        let hx = sx - 36.6 * s * cos(ang), hy = sy - 36.6 * s * sin(ang)
        let length = hypot(hx - px, hy - py)
        let metal = LinearGradient(stops: [
            .init(color: Color(dinizHex: 0x4A4C51), location: 0), .init(color: Color(dinizHex: 0xBFC1C5), location: 0.16),
            .init(color: Color(dinizHex: 0xFAFAFB), location: 0.3), .init(color: Color(dinizHex: 0xABADB2), location: 0.5),
            .init(color: Color(dinizHex: 0xE4E5E8), location: 0.76), .init(color: Color(dinizHex: 0x4F5156), location: 1),
        ], startPoint: .top, endPoint: .bottom)
        let shell = LinearGradient(colors: [Color(dinizHex: 0xFBFBFC), Color(dinizHex: 0xA7A9AE), Color(dinizHex: 0xE3E4E7), Color(dinizHex: 0x6E7075)], startPoint: .topLeading, endPoint: .bottomTrailing)
        let ball = RadialGradient(colors: [Color(dinizHex: 0xF7F7F8), Color(dinizHex: 0xA9ABB0), Color(dinizHex: 0x55575C)], center: UnitPoint(x: 0.38, y: 0.32), startRadius: 0, endRadius: 1)
        return ZStack(alignment: .topLeading) {
            // Contrepoids : tige, bague noire, bague moletée, cylindre d'acier tourné, embout
            Canvas { context, _ in
                context.translateBy(x: px, y: py)
                context.rotate(by: .radians(ang + .pi))
                context.scaleBy(x: s, y: s)
                func rect(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat, _ radius: CGFloat, _ shading: GraphicsContext.Shading) {
                    context.fill(Path(roundedRect: CGRect(x: x, y: y, width: width, height: height), cornerRadius: radius), with: shading)
                }
                let steel = GraphicsContext.Shading.linearGradient(Gradient(stops: [
                    .init(color: Color(dinizHex: 0x4A4C51), location: 0), .init(color: Color(dinizHex: 0xBFC1C5), location: 0.16),
                    .init(color: Color(dinizHex: 0xFAFAFB), location: 0.3), .init(color: Color(dinizHex: 0xABADB2), location: 0.5),
                    .init(color: Color(dinizHex: 0xE4E5E8), location: 0.76), .init(color: Color(dinizHex: 0x4F5156), location: 1),
                ]), startPoint: CGPoint(x: 0, y: -14), endPoint: CGPoint(x: 0, y: 14))
                rect(16, -2.3, 50, 4.6, 2.3, steel)
                rect(28.6, -9, 3.4, 18, 1.4, .color(Color(dinizHex: 0x141416)))
                rect(32.4, -11.5, 5.6, 23, 1, steel)
                for k in 0..<8 {
                    let x = 32.9 + CGFloat(k) * 0.62
                    var line = Path(); line.move(to: CGPoint(x: x, y: -11.5)); line.addLine(to: CGPoint(x: x, y: 11.5))
                    context.stroke(line, with: .color(.black.opacity(0.3)), lineWidth: 0.3)
                }
                rect(38.6, -14, 23.4, 28, 2.6, steel)
                rect(38.6, -14, 1.4, 28, 0.7, .color(.white.opacity(0.5)))
                rect(60.6, -14, 1.4, 28, 0.7, .color(.black.opacity(0.3)))
                rect(62, -6, 2.6, 12, 1.1, steel)
            }
            .frame(width: w, height: h)
            // Le roulement
            ZStack {
                Circle().fill(ball).frame(width: 54 * s, height: 54 * s)
                Circle().stroke(.black.opacity(0.35), lineWidth: s).frame(width: 36 * s, height: 36 * s)
                Circle().fill(Color(dinizHex: 0x1B1B1E)).overlay(Circle().stroke(shell, lineWidth: 2 * s)).frame(width: 20 * s, height: 20 * s)
            }
            .position(x: px, y: py)
            // Le tube effilé
            Canvas { context, _ in
                context.translateBy(x: px, y: py)
                context.rotate(by: .radians(ang))
                var outer = Path()
                outer.move(to: CGPoint(x: 0, y: -5.6 * s)); outer.addLine(to: CGPoint(x: length, y: -3.6 * s))
                outer.addLine(to: CGPoint(x: length, y: 3.6 * s)); outer.addLine(to: CGPoint(x: 0, y: 5.6 * s)); outer.closeSubpath()
                context.fill(outer, with: .color(Color(dinizHex: 0x232427)))
                var inner = Path()
                inner.move(to: CGPoint(x: 0, y: -4.4 * s)); inner.addLine(to: CGPoint(x: length, y: -2.6 * s))
                inner.addLine(to: CGPoint(x: length, y: 2.6 * s)); inner.addLine(to: CGPoint(x: 0, y: 4.4 * s)); inner.closeSubpath()
                context.fill(inner, with: .linearGradient(Gradient(stops: [
                    .init(color: Color(dinizHex: 0x4A4C51), location: 0), .init(color: Color(dinizHex: 0xBFC1C5), location: 0.16),
                    .init(color: Color(dinizHex: 0xFAFAFB), location: 0.3), .init(color: Color(dinizHex: 0xABADB2), location: 0.5),
                    .init(color: Color(dinizHex: 0xE4E5E8), location: 0.76), .init(color: Color(dinizHex: 0x4F5156), location: 1),
                ]), startPoint: CGPoint(x: 0, y: -4.4 * s), endPoint: CGPoint(x: 0, y: 4.4 * s)))
            }
            .frame(width: w, height: h)
            .shadow(color: .black.opacity(0.6), radius: 3.5 * s, x: 3 * s, y: 5 * s)
            // La tête de lecture : coquille effilée, cellule noire et ses vis, la pointe discrète, un lève-bras court
            Canvas { context, _ in
                context.translateBy(x: hx, y: hy)
                context.rotate(by: .radians(ang))
                context.scaleBy(x: s, y: s)
                context.fill(Path(roundedRect: CGRect(x: -7, y: -3.4, width: 10, height: 6.8), cornerRadius: 1.6), with: .color(Color(dinizHex: 0xB5B7BB)))
                var body = Path()
                body.move(to: CGPoint(x: 2, y: -4.4)); body.addLine(to: CGPoint(x: 10, y: -8.4)); body.addLine(to: CGPoint(x: 32.5, y: -8.4))
                body.addQuadCurve(to: CGPoint(x: 36, y: -5), control: CGPoint(x: 36, y: -8.4)); body.addLine(to: CGPoint(x: 36, y: 5))
                body.addQuadCurve(to: CGPoint(x: 32.5, y: 8.4), control: CGPoint(x: 36, y: 8.4)); body.addLine(to: CGPoint(x: 10, y: 8.4))
                body.addLine(to: CGPoint(x: 2, y: 4.4)); body.closeSubpath()
                context.fill(body, with: .linearGradient(Gradient(colors: [Color(dinizHex: 0xFBFBFC), Color(dinizHex: 0xA7A9AE), Color(dinizHex: 0xE3E4E7), Color(dinizHex: 0x6E7075)]), startPoint: CGPoint(x: 2, y: -8.4), endPoint: CGPoint(x: 36, y: 8.4)))
                context.stroke(body, with: .color(.black.opacity(0.4)), lineWidth: 0.6)
                context.fill(Path(roundedRect: CGRect(x: 12.5, y: -6.2, width: 20, height: 12.4), cornerRadius: 1.8), with: .linearGradient(Gradient(colors: [Color(dinizHex: 0x26262A), Color(dinizHex: 0x0B0B0C)]), startPoint: CGPoint(x: 0, y: -6.2), endPoint: CGPoint(x: 0, y: 6.2)))
                for y in [-3.6, 3.6] {
                    context.fill(Path(ellipseIn: CGRect(x: 17 - 1.05, y: y - 1.05, width: 2.1, height: 2.1)), with: .color(Color(dinizHex: 0xC9CBCF)))
                }
                context.fill(Path(ellipseIn: CGRect(x: 36.1, y: -0.5, width: 1, height: 1)), with: .color(.white.opacity(0.85)))
                var lift = Path(); lift.move(to: CGPoint(x: 30.5, y: -8.4)); lift.addCurve(to: CGPoint(x: 33.6, y: -10.2), control1: CGPoint(x: 31.2, y: -9.6), control2: CGPoint(x: 32.2, y: -10.2))
                context.stroke(lift, with: .color(Color(dinizHex: 0xC9CBCF)), style: StrokeStyle(lineWidth: 1.3, lineCap: .round))
            }
            .frame(width: w, height: h)
            .shadow(color: .black.opacity(0.5), radius: 2.5 * s, x: 2 * s, y: 3 * s)
        }
        .frame(width: w, height: h)
        .allowsHitTesting(false)
    }
}

// MARK: - Les trois autres habillages

/// Le magnéto à bandes : deux bobines qui tournent, la bande tendue entre elles, la photo au centre.
struct ReelToReelView: View {
    let cover: UIImage?
    let coverURL: URL?
    let title: String
    let isSpinning: Bool

    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height, reel = min(w * 0.42, h * 0.62)
            ZStack {
                RoundedRectangle(cornerRadius: w * 0.04).fill(LinearGradient(colors: [Color(dinizHex: 0x26262A), Color(dinizHex: 0x111113)], startPoint: .top, endPoint: .bottom))
                    .shadow(color: .black.opacity(0.6), radius: 12, y: 8)
                Path { path in
                    path.move(to: CGPoint(x: w * 0.27, y: h * 0.4 + reel * 0.42)); path.addLine(to: CGPoint(x: w * 0.5, y: h * 0.86))
                    path.addLine(to: CGPoint(x: w * 0.73, y: h * 0.4 + reel * 0.42))
                }
                .stroke(Color(dinizHex: 0x3A2A20), lineWidth: 2)
                Spin(isSpinning: isSpinning, period: 2.6) { angle in
                    HStack(spacing: w * 0.04) {
                        Reel(size: reel).rotationEffect(angle)
                        Reel(size: reel).rotationEffect(angle + .degrees(40))
                    }
                }
                .position(x: w / 2, y: h * 0.4)
                HabillageCover(cover: cover, coverURL: coverURL, title: title)
                    .frame(width: w * 0.16, height: w * 0.16)
                    .clipShape(RoundedRectangle(cornerRadius: 4))
                    .position(x: w / 2, y: h * 0.86)
            }
        }
        .aspectRatio(1 / 0.76, contentMode: .fit)
        .accessibilityLabel("Magnéto à bandes")
    }

    private struct Reel: View {
        let size: CGFloat
        var body: some View {
            ZStack {
                Circle().fill(Color(dinizHex: 0x2A1E17)).frame(width: size * 0.78, height: size * 0.78)
                Circle().strokeBorder(Color(dinizHex: 0xC9CBCF), lineWidth: size * 0.03)
                ForEach(0..<3, id: \.self) { k in
                    Capsule().fill(Color(dinizHex: 0xC9CBCF)).frame(width: size * 0.05, height: size * 0.42)
                        .offset(y: -size * 0.2).rotationEffect(.degrees(Double(k) * 120))
                }
                Circle().fill(Color(dinizHex: 0xE4E5E8)).frame(width: size * 0.12, height: size * 0.12)
            }
            .frame(width: size, height: size)
        }
    }
}

/// La pochette : la photo en carré, le disque qui sort à moitié et tourne.
struct SleeveView: View {
    let cover: UIImage?
    let coverURL: URL?
    let title: String
    let isSpinning: Bool

    var body: some View {
        GeometryReader { geo in
            let side = min(geo.size.width * 0.66, geo.size.height * 0.92)
            ZStack {
                Spin(isSpinning: isSpinning, period: 1.8) { angle in
                    ZStack {
                        Circle().fill(Color(dinizHex: 0x0A0A0B))
                        ForEach(0..<14, id: \.self) { k in
                            Circle().stroke(.white.opacity(0.05), lineWidth: 0.6).padding(side * 0.04 + CGFloat(k) * side * 0.022)
                        }
                        HabillageCover(cover: cover, coverURL: coverURL, title: title)
                            .frame(width: side * 0.34, height: side * 0.34).clipShape(Circle())
                    }
                    .frame(width: side * 0.94, height: side * 0.94)
                    .rotationEffect(angle)
                }
                .offset(x: side * 0.3)
                HabillageCover(cover: cover, coverURL: coverURL, title: title)
                    .frame(width: side, height: side)
                    .clipShape(RoundedRectangle(cornerRadius: 3))
                    .shadow(color: .black.opacity(0.55), radius: 14, x: 6, y: 10)
                    .offset(x: -side * 0.12)
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .aspectRatio(1 / 0.76, contentMode: .fit)
        .accessibilityLabel("Pochette")
    }
}

/// L'onde : la photo assombrie, des barres qui suivent la musique.
struct WaveView: View {
    let cover: UIImage?
    let coverURL: URL?
    let isPlaying: Bool

    var body: some View {
        ZStack {
            HabillageCover(cover: cover, coverURL: coverURL, title: "")
                .overlay(Color.black.opacity(0.45))
            // Les barres se règlent sur la taille de l'onde : la vignette du choix ne déborde pas.
            GeometryReader { geo in
                let slot = geo.size.width * 0.8 / 22
                TimelineView(.animation(paused: !isPlaying)) { context in
                    let t = context.date.timeIntervalSinceReferenceDate
                    HStack(alignment: .center, spacing: slot * 0.55) {
                        ForEach(0..<22, id: \.self) { k in
                            let level = 0.25 + 0.75 * abs(sin(t * 3.1 + Double(k) * 0.7) * cos(t * 1.7 + Double(k) * 0.31))
                            Capsule().fill(.white.opacity(0.92)).frame(width: slot * 0.45, height: geo.size.height * 0.5 * level)
                        }
                    }
                    .frame(width: geo.size.width, height: geo.size.height)
                }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipped()
        .clipShape(RoundedRectangle(cornerRadius: 6))
        .accessibilityLabel("Onde")
    }
}
