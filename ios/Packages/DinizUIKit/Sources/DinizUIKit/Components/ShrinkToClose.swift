import SwiftUI

/// Fermer une œuvre ouverte en plein écran, partout de la même façon : un glissé franc vers la droite, la page suit le
/// doigt en rétrécissant, l'écran d'avant réapparaît derrière ; relâchée assez loin, elle finit de rétrécir et se ferme.
struct ShrinkToClose: ViewModifier {
    /// Les sens qui ferment : vers la droite pour une œuvre ; une story ferme aussi vers la gauche et vers le bas.
    let directions: ShrinkDirections
    /// Le glissé peut-il fermer depuis ce point ? (Un carrousel ne ferme que depuis le bord gauche, par exemple.)
    let canStart: (CGPoint) -> Bool
    let onClose: () -> Void
    /// Le glissé en cours. État de geste : s'il est interrompu (un carrousel, un défilement prend la main), il revient
    /// de lui-même à zéro, avec un ressort ; la page ne reste jamais à moitié rétrécie.
    @GestureState(resetTransaction: Transaction(animation: .spring(duration: 0.3))) private var drag: CGSize = .zero
    @State private var isLeaving = false
    @State private var height: CGFloat = 0
    /// Pendant le glissé (et un instant après), les boutons de la page ne réagissent pas : la page suit le doigt, le
    /// bouton sous le doigt croirait sinon qu'on l'a touché (le nom de l'artiste ouvrait son profil au lieu de fermer).
    @State private var guardState = PageDragGuard()

    /// Avancée du geste, de 0 (page entière) à 1.
    private var progress: CGFloat { reach(drag) }

    func body(content: Content) -> some View {
        content
            .environment(\.dinizPageDragGuard, guardState)
            // Le masque couvre tout l'écran, sous la barre d'état et l'indicateur : rien n'est coupé tant qu'on ne glisse pas.
            .mask(RoundedRectangle(cornerRadius: 44 * progress).ignoresSafeArea())
            .scaleEffect(isLeaving ? 0.3 : 1 - 0.45 * progress)
            .offset(x: drag.width * 0.5, y: drag.height * 0.5)
            .opacity(isLeaving ? 0 : 1)
            .background(Color.black.opacity(0.9 * (1 - progress)).ignoresSafeArea())
            .presentationBackground(.clear)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            .simultaneousGesture(
                DragGesture(minimumDistance: 24)
                    .updating($drag) { value, state, _ in
                        // Un glissé franc vers la droite (puis libre) : le défilement vertical et le carrousel restent libres.
                        if state != .zero || isClosing(value) { state = value.translation }
                    }
                    .onEnded { value in
                        guard isClosing(value), !isLeaving else { return }
                        if reach(value.translation) > 0.35 || reach(value.predictedEndTranslation) >= 1 { leave() }
                    }
            )
            .onChange(of: drag == .zero) { _, idle in guardState.moved(idle: idle) }
            .accessibilityAction(.escape, onClose)
    }

    /// Le geste est-il un retour : franc, dans un des sens qui ferment, depuis un point d'où l'on peut fermer ?
    private func isClosing(_ value: DragGesture.Value) -> Bool {
        // Le bas de l'écran appartient à la barre de lecture : y glisser fait avancer la vidéo, jamais fermer.
        let onBar = height > 0 && value.startLocation.y > height - Self.bottomGuard
        return !onBar && reach(value.translation) > 0 && canStart(value.startLocation)
    }

    /// Jusqu'où un déplacement mène la fermeture, de 0 à 1 : seul compte un mouvement franc dans un sens permis (un
    /// glissé vers le haut, ou de biais, ne ferme jamais).
    private func reach(_ t: CGSize) -> CGFloat {
        let along: CGFloat
        if abs(t.width) > abs(t.height) * 1.5 {
            along = t.width > 0 ? (directions.contains(.right) ? t.width : 0) : (directions.contains(.left) ? -t.width : 0)
        } else if t.height > abs(t.width) * 1.5 {
            along = directions.contains(.down) ? t.height : 0
        } else {
            along = 0
        }
        return min(max(along, 0) / 320, 1)
    }

    /// La hauteur du bas de l'écran réservée à la barre de lecture (barre d'onglets ou d'accueil comprise).
    static let bottomGuard: CGFloat = 110

    /// La page finit de rétrécir et s'efface, puis la visionneuse se ferme sans autre animation.
    private func leave() {
        withAnimation(.easeOut(duration: 0.2)) { isLeaving = true }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) {
            var transaction = Transaction()
            transaction.disablesAnimations = true
            withTransaction(transaction) { onClose() }
        }
    }
}

/// Le glissé de fermeture est-il en cours ? Les boutons d'une page qui se ferme d'un glissé le demandent avant d'agir.
@MainActor
public final class PageDragGuard {
    private(set) var isDragging = false
    private var release: Task<Void, Never>?

    public init() {}

    /// Le glissé commence (ou continue), ou s'arrête : l'arrêt laisse un court délai, le temps que le doigt se lève.
    func moved(idle: Bool) {
        release?.cancel()
        guard idle else {
            isDragging = true
            return
        }
        release = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            self?.isDragging = false
        }
    }

    /// L'action d'un bouton, sauf si le toucher était en fait le glissé de fermeture.
    public func guarded(_ action: @escaping () -> Void) -> () -> Void {
        { [weak self] in
            if self?.isDragging != true { action() }
        }
    }
}

private struct PageDragGuardKey: EnvironmentKey {
    static let defaultValue: PageDragGuard? = nil
}

extension EnvironmentValues {
    /// Le garde du glissé de fermeture de la page plein écran en cours ; `nil` ailleurs (le fil, sans glissé).
    public var dinizPageDragGuard: PageDragGuard? {
        get { self[PageDragGuardKey.self] }
        set { self[PageDragGuardKey.self] = newValue }
    }
}

/// Les sens d'un glissé qui ferment une page plein écran (jamais vers le haut).
public struct ShrinkDirections: OptionSet, Sendable {
    public let rawValue: Int
    public init(rawValue: Int) { self.rawValue = rawValue }

    public static let right = ShrinkDirections(rawValue: 1)
    public static let left = ShrinkDirections(rawValue: 2)
    public static let down = ShrinkDirections(rawValue: 4)
}

extension View {
    /// Fermer d'un glissé vers la droite, comme une œuvre ouverte depuis un profil (ou le plein écran de l'Infinite) ;
    /// `directions` ajoute d'autres sens (une story ferme aussi vers la gauche et vers le bas).
    public func shrinkToClose(
        directions: ShrinkDirections = .right, canStart: @escaping (CGPoint) -> Bool = { _ in true },
        onClose: @escaping () -> Void
    ) -> some View {
        modifier(ShrinkToClose(directions: directions, canStart: canStart, onClose: onClose))
    }
}
