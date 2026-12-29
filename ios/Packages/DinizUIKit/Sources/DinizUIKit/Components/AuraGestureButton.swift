import SwiftUI
import UIKit
import DinizDomain

/// Bouton Aura : les cinq crans autour du bouton gardent mon don sur cette œuvre : verts en positif, rouges en négatif,
/// et le négatif se remplit à l'envers (le miroir), l'éclat du bouton en creux.
/// Un toucher ajoute 1 point dans le sens déjà choisi. Un appui long passe en réglage : glisser vers le haut monte,
/// vers le bas descend, de −5 à +5, en passant par 0. Le 0 retient le doigt un peu plus longtemps (une vibration franche) :
/// relâcher là reprend le don.
/// Les crans hors de portée (en duel, les points déjà mis sur l'autre œuvre) restent dessinés, grisés : le geste s'y arrête.
/// En duel, les 5 points se partagent entre les deux œuvres : rien ne se retire, le geste s'arrête aussi à 0.
public struct AuraGestureButton: View {
    private let mine: MyWorkAura?
    private let onCommit: (Int) -> Void
    private let onFull: (MyWorkAura) -> Void
    private let onAdjust: ((Int?) -> Void)?

    @State private var isAdjusting = false
    @State private var value = 0
    @State private var start = 0
    @State private var holding: Task<Void, Never>?
    /// Un appui ne donne qu'une fois, même si le système signale deux fois la fin du geste.
    @State private var press = PressToken()
    /// Le glissé qui ferme la page : un retour commencé sur le bouton ne donne rien.
    @Environment(\.dinizPageDragGuard) private var dragGuard

    private static let holdDelay: Duration = .milliseconds(320)
    private static let defaultCap = 5
    /// Distance du doigt pour un cran.
    static let step: CGFloat = 22
    /// Demi-largeur du 0 : on y reste retenu, de part et d'autre.
    static let zeroHold: CGFloat = 34

    /// - Parameters:
    ///   - mine: mon don sur cette œuvre (`nil` sans compte ou avant chargement : on laisse donner, le serveur répondra).
    ///   - onCommit: la valeur voulue sur l'œuvre, de −5 à +5 (0 reprend le don).
    ///   - onFull: toucher sur une œuvre qui a déjà reçu tout ce que je peux lui donner dans ce sens.
    ///   - onAdjust: la valeur sous le doigt pendant le réglage, puis `nil` au lâcher (en duel, l'autre œuvre grise ses
    ///     crans au fur et à mesure).
    public init(
        mine: MyWorkAura?, onCommit: @escaping (Int) -> Void, onFull: @escaping (MyWorkAura) -> Void,
        onAdjust: ((Int?) -> Void)? = nil
    ) {
        self.mine = mine
        self.onCommit = onCommit
        self.onFull = onFull
        self.onAdjust = onAdjust
    }

    /// La valeur sous le doigt : depuis `start`, `dragUp` points vers le haut (négatif vers le bas), entre `floor` et `cap`.
    static func value(from start: Int, dragUp: CGFloat, cap: Int, floor: Int) -> Int {
        func position(_ v: Int) -> CGFloat {
            v == 0 ? 0 : CGFloat(v.signum()) * (zeroHold + (CGFloat(abs(v)) - 0.5) * step)
        }
        let x = position(start) + dragUp
        guard abs(x) > zeroHold else { return 0 }
        let magnitude = min(cap, Int(((abs(x) - zeroHold) / step).rounded(.up)))
        return x > 0 ? magnitude : max(floor, -magnitude)
    }

    public var body: some View {
        ZStack {
            ForEach(0..<notches, id: \.self) { index in
                AuraNotch(index: index, count: notches, lineWidth: 2.4)
                    .stroke(notchStyle(index), style: StrokeStyle(lineWidth: 2.4, lineCap: .round))
            }
            .animation(.easeOut(duration: 0.15), value: shown)
            .animation(.easeOut(duration: 0.2), value: cap)
            if shown < 0 {
                // Le miroir : l'éclat se vide, sur un fond sombre cerclé de blanc.
                AuraSparkleShape()
                    .stroke(.white, style: StrokeStyle(lineWidth: 1.3, lineJoin: .round))
                    .frame(width: 17, height: 17)
                    .frame(width: 36, height: 36)
                    .background(Circle().fill(Color.black.opacity(0.78)))
                    .overlay(Circle().strokeBorder(.white.opacity(0.9), lineWidth: 1.5))
            } else {
                AuraSparkleShape()
                    .fill(.white)
                    .frame(width: 17, height: 17)
                    .frame(width: 36, height: 36)
                    .background(Circle().fill(LinearGradient(colors: DinizGradient.aube, startPoint: .topLeading, endPoint: .bottomTrailing)).opacity(0.85))
            }
        }
        .frame(width: 44, height: 44)
        // Sur mon œuvre, le bouton est éteint : visible, mais il ne réagit pas.
        .opacity(isOwn ? 0.4 : 1)
        .scaleEffect(isAdjusting ? 1.12 : 1)
        .animation(.spring(duration: 0.2), value: isAdjusting)
        .overlay(alignment: .top) {
            Text(shown == 0 ? "0" : "\(shown < 0 ? "−" : "+") \(abs(shown))")
                .font(DinizFont.interface(DinizFontSize.figure * 0.6, weight: .bold))
                .foregroundStyle(.white)
                .shadow(color: .black.opacity(0.5), radius: 6)
                .contentTransition(.numericText(value: Double(shown)))
                .fixedSize()
                .offset(y: -56)
                .opacity(isAdjusting ? 1 : 0)
                .allowsHitTesting(false)
        }
        .contentShape(Circle())
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { drag in
                    if !press.began || press.ended { begin() }
                    press.sideways = max(press.sideways, abs(drag.translation.width))
                    // Un glissé franc entre en réglage sans attendre.
                    if !isAdjusting, abs(drag.translation.height) > 12 { enterAdjusting() }
                    guard isAdjusting else { return }
                    let next = Self.value(from: start, dragUp: -drag.translation.height, cap: cap, floor: floor)
                    if next != value {
                        value = next
                        feedback(next)
                        onAdjust?(next)
                    }
                }
                .onEnded { _ in end() },
            // Éteint sur mon œuvre : le bouton garde le toucher (rien ne passe à la vidéo dessous) mais n'en fait rien.
            including: isOwn ? .none : .all
        )
        .accessibilityElement()
        .accessibilityLabel(isOwn ? String(localized: "Ton œuvre") : String(localized: "Aura donnée à cette œuvre"))
        .accessibilityValue(isOwn ? String(localized: "L'aura vient des autres") : given == 0 ? String(localized: "Rien donné") : (given > 0 ? String(localized: "plus \(abs(given)) sur \(cap)") : String(localized: "moins \(abs(given)) sur \(cap)")))
        .accessibilityHint(hint)
        .accessibilityAdjustableAction { direction in
            guard !isOwn else { return }
            switch direction {
            case .increment: if given < cap { onCommit(given + 1) }
            case .decrement: if given > floor { onCommit(given - 1) }
            @unknown default: break
            }
        }
    }

    private var given: Int { mine?.points ?? 0 }
    private var isOwn: Bool { mine?.isOwn ?? false }
    private var cap: Int { mine?.cap ?? Self.defaultCap }
    private var isDuel: Bool { mine?.isDuel ?? false }
    private var floor: Int { mine?.floor ?? -Self.defaultCap }
    private var hint: Text {
        if isOwn { return Text(verbatim: "") }
        return isDuel
            ? Text("Balaie vers le haut ou le bas pour régler ton vote, de 0 à \(cap)")
            : Text("Balaie vers le haut ou le bas pour régler ton don, de moins \(cap) à plus \(cap)")
    }
    /// Toujours les cinq crans (ou plus si le plafond le demande) : ceux au-delà du plafond sont grisés.
    private var notches: Int { max(cap, Self.defaultCap) }
    /// Ce que montrent les crans : la valeur en réglage, sinon mon don.
    private var shown: Int { isAdjusting ? value : given }

    private func notchStyle(_ index: Int) -> AnyShapeStyle {
        // Le négatif se remplit à l'envers depuis le haut : les derniers crans d'abord.
        let lit = shown < 0 ? index >= notches - abs(shown) : index < shown
        // Hors de portée : du côté où le don ne peut plus aller (au bout du sens choisi).
        let locked = shown < 0 ? index < notches - cap : index >= cap
        if locked && !lit { return AnyShapeStyle(Color.white.opacity(0.07)) }
        guard lit else { return AnyShapeStyle(Color.white.opacity(0.26)) }
        return AnyShapeStyle(
            LinearGradient(colors: shown < 0 ? DinizGradient.negative : DinizGradient.positive, startPoint: .topLeading, endPoint: .bottomTrailing)
        )
    }

    private func begin() {
        press = PressToken()
        press.began = true
        start = given
        value = given
        holding = Task { @MainActor in
            try? await Task.sleep(for: Self.holdDelay)
            guard !Task.isCancelled, !press.ended else { return }
            enterAdjusting()
        }
    }

    private func enterAdjusting() {
        guard !isAdjusting else { return }
        holding?.cancel()
        isAdjusting = true
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    /// Une vibration par cran ; plus franche sur le 0 (le rappel du geste) et sur ±5.
    private func feedback(_ next: Int) {
        if next == 0 {
            UIImpactFeedbackGenerator(style: .rigid).impactOccurred(intensity: 1)
        } else if abs(next) == cap {
            UIImpactFeedbackGenerator(style: .heavy).impactOccurred()
        } else {
            UISelectionFeedbackGenerator().selectionChanged()
        }
    }

    private func end() {
        guard press.began, !press.ended else { return }
        press.ended = true
        holding?.cancel()
        if isAdjusting {
            isAdjusting = false
            if value != start { onCommit(value) }
            onAdjust?(nil)
        } else if press.sideways > 16 || dragGuard?.isDragging == true {
            // Un glissé de côté (le retour en arrière) n'est pas un toucher : rien n'est donné.
            return
        } else if isDuel, max(given, 0) < cap {
            // En duel, un toucher donne toujours : 1 point de plus.
            onCommit(max(given, 0) + 1)
        } else if !isDuel, abs(given) < cap {
            // Un toucher : 1 point de plus, dans le sens déjà choisi (en positif si rien n'est donné).
            onCommit(given + (given < 0 ? -1 : 1))
        } else if let mine {
            onFull(mine)
        }
    }
}

/// Jeton d'un appui : référence partagée, donc à jour même entre deux rendus.
private final class PressToken {
    var began = false
    var ended = false
    /// Le plus grand écart de côté du doigt pendant l'appui.
    var sideways: CGFloat = 0
}
