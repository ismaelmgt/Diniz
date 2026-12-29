import AVFAudio
import SwiftUI
import UIKit
import DinizUIKit

/// L'écran d'un appel, plein écran : la personne, où en est l'appel (sonnerie, durée), le code de sécurité, et trois
/// boutons (micro, haut-parleur, raccrocher). Un appel reçu sonne sur l'écran natif de CallKit ; celui-ci prend le
/// relais une fois décroché.
@available(iOS 26, *)
struct VoiceCallScreen: View {
    let center: VoiceCallCenter
    let session: VoiceCallSession
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(spacing: 0) {
            topBar
            Spacer(minLength: DinizSpacing.xl)
            person
            Spacer(minLength: DinizSpacing.xl)
            if let code = session.securityCode, !session.isOver { securityCode(code) }
            Spacer(minLength: DinizSpacing.xxl)
            controls
                .padding(.bottom, DinizSpacing.xxl)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(DinizPalette.background.ignoresSafeArea())
        .animation(.easeOut(duration: 0.25), value: session.phase)
        .animation(.easeOut(duration: 0.25), value: session.securityCode)
    }

    // MARK: Haut

    /// Fermer, seulement quand l'appel est fini (un échec reste affiché le temps de le lire).
    private var topBar: some View {
        HStack {
            if session.isOver {
                DinizCloseButton { center.dismiss() }
            }
            Spacer()
        }
        .frame(height: 44)
    }

    // MARK: La personne

    private var person: some View {
        VStack(spacing: DinizSpacing.lg) {
            DinizAvatar(url: session.peer.avatarURL, name: session.peer.displayName, size: 112)
            VStack(spacing: DinizSpacing.xs) {
                Text(verbatim: session.peer.displayName)
                    .font(DinizFont.interface(DinizFontSize.title, weight: .semibold))
                    .dinizTracking(-0.6)
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
                status
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(statusColor)
                    .monospacedDigit()
                    .multilineTextAlignment(.center)
            }
            // Le cachet : dès que la clé de l'appel est faite des deux côtés, l'appel est chiffré de bout en bout.
            if session.securityCode != nil, !session.isOver { encryptionSeal.transition(.opacity.combined(with: .scale(scale: 0.95))) }
            if case .ended(.failed) = session.phase, AVAudioApplication.shared.recordPermission == .denied {
                DinizBarWord(verbatim: String(localized: "Ouvrir les Réglages")) {
                    if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private var status: some View {
        switch session.phase {
        case .calling: Text("Sonnerie…")
        case .ringing: Text("Appel entrant…")
        case .connecting: Text("Connexion…")
        case .active(let since):
            TimelineView(.periodic(from: since, by: 1)) { context in
                Text(verbatim: Duration.seconds(max(0, context.date.timeIntervalSince(since).rounded(.down)))
                    .formatted(.time(pattern: .minuteSecond)))
            }
        case .ended(let outcome):
            switch outcome {
            case .hungUp: Text("Appel terminé")
            case .declined: Text("Appel refusé")
            case .missed: Text("Pas de réponse")
            case .busy: Text("Déjà en appel")
            case .canceled: Text("Appel annulé")
            case .failed(let message): Text(verbatim: message)
            }
        }
    }

    private var statusColor: Color {
        if case .ended(.failed) = session.phase { return DinizPalette.auraText }
        return DinizPalette.textSecondary
    }

    // MARK: Cachet du chiffrement

    /// Un cachet plein, sous le nom : le chiffrement de bout en bout est actif (clés X25519 + ML-KEM-768).
    private var encryptionSeal: some View {
        HStack(spacing: 6) {
            Image(systemName: "lock.fill")
                .font(.system(size: 11, weight: .semibold))
            Text("Chiffré de bout en bout · post-quantique")
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .foregroundStyle(DinizPalette.onPrimary)
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(Capsule().fill(DinizPalette.textPrimary))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Appel chiffré de bout en bout, avec une clé post-quantique"))
    }

    // MARK: Code de sécurité

    private func securityCode(_ code: String) -> some View {
        VStack(spacing: DinizSpacing.sm) {
            Label {
                Text(verbatim: code)
                    .font(DinizFont.interface(DinizFontSize.title, weight: .semibold))
                    .monospacedDigit()
                    .dinizTracking(2)
            } icon: {
                Image(systemName: "lock")
                    .font(.system(size: 16, weight: .medium))
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .environment(\.layoutDirection, .leftToRight)
            Text("Le même code chez vous deux : l'appel est chiffré de bout en bout.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.vertical, DinizSpacing.lg)
        .padding(.horizontal, DinizSpacing.xl)
        .frame(maxWidth: .infinity)
        .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: DinizRadius.md).stroke(DinizPalette.border, lineWidth: 0.5))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("Code de sécurité \(code). Le même code chez vous deux : l'appel est chiffré de bout en bout."))
        .transition(.opacity)
    }

    // MARK: Boutons

    private var controls: some View {
        HStack(alignment: .top, spacing: DinizSpacing.xxl) {
            if !session.isOver {
                CallControl(
                    symbol: session.isMuted ? "mic.slash" : "mic",
                    title: session.isMuted ? String(localized: "Micro coupé") : String(localized: "Micro"),
                    isOn: session.isMuted
                ) { center.toggleMute() }
                CallControl(
                    symbol: "speaker.wave.2",
                    title: String(localized: "Haut-parleur"),
                    isOn: session.isSpeaker
                ) { center.toggleSpeaker() }
                CallControl(symbol: "phone.down.fill", title: String(localized: "Raccrocher"), isHangUp: true) {
                    center.hangUp()
                }
            }
        }
        .frame(minHeight: 100)
    }
}

/// Un rond de 72 points et son nom dessous ; allumé : plein, comme un bouton actif de l'app.
private struct CallControl: View {
    let symbol: String
    let title: String
    var isOn = false
    var isHangUp = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: DinizSpacing.sm) {
                Image(systemName: symbol)
                    .font(.system(size: 24, weight: .medium))
                    .foregroundStyle(foreground)
                    .frame(width: 72, height: 72)
                    .background(Circle().fill(background))
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .frame(width: 88)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(title))
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }

    private var background: Color {
        if isHangUp { return DinizPalette.live }
        return isOn ? DinizPalette.textPrimary : DinizPalette.surfaceRaised
    }

    private var foreground: Color {
        if isHangUp { return DinizPalette.onLive }
        return isOn ? DinizPalette.onPrimary : DinizPalette.textPrimary
    }
}
