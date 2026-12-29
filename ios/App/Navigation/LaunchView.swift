import SwiftUI
import DinizUIKit

/// L'écran de chargement : le lion de l'écran de lancement, à la même place et à la même taille (on passe de l'un à
/// l'autre sans que rien ne bouge), qui respire doucement tant que l'app vérifie le compte. Si c'est long (premier
/// lancement, réseau lent), une ligne le dit ; si le serveur ne répond pas, l'app réessaie seule.
struct LaunchView: View {
    let isUnreachable: Bool
    @State private var breathing = false
    @State private var isSlow = false
    @State private var isVerySlow = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            DinizPalette.background.ignoresSafeArea()
            Image("LaunchLion")
                .resizable()
                .frame(width: 128, height: 128)
                .scaleEffect(breathing && !reduceMotion ? 1.05 : 1)
                .opacity(breathing && !reduceMotion ? 0.82 : 1)
                .accessibilityLabel("Diniz")
            if isSlow || isUnreachable {
                VStack {
                    Spacer()
                    Text(isUnreachable
                         ? "Le serveur ne répond pas. Nouvel essai dans un instant…"
                         : isVerySlow ? "Le serveur met du temps à répondre…" : "Chargement…")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, DinizSpacing.xl)
                        .padding(.bottom, 96)
                        .contentTransition(.opacity)
                }
                .transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.3), value: isUnreachable)
        .task {
            withAnimation(.easeInOut(duration: 1.3).repeatForever(autoreverses: true)) { breathing = true }
            try? await Task.sleep(for: .seconds(1.5))
            withAnimation(.easeInOut(duration: 0.3)) { isSlow = true }
            try? await Task.sleep(for: .seconds(4.5))
            withAnimation(.easeInOut(duration: 0.3)) { isVerySlow = true }
        }
    }
}
