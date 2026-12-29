import SwiftUI
import DinizDomain
import DinizUIKit

/// « Qui peut m'écrire » : tout le monde, les comptes que je suis, personne ; accusés de lecture ; photos des inconnus.
/// Ouverte depuis les Paramètres (catégorie « Qui voit quoi ») et depuis les détails d'une conversation.
public struct ChatSettingsScreen: View {
    let center: MessagesCenter

    public init(center: MessagesCenter) {
        self.center = center
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.xl) {
                Text("Messages")
                    .font(DinizFont.interface(32, weight: .bold))
                    .dinizTracking(-0.8)
                    .foregroundStyle(DinizPalette.textPrimary)
                if let settings = center.settings {
                    section(String(localized: "QUI PEUT M'ÉCRIRE")) {
                        ForEach(WhoCanWrite.allCases) { option in
                            Button {
                                var updated = settings
                                updated.whoCanWrite = option
                                Task { await center.save(updated) }
                            } label: {
                                HStack(spacing: DinizSpacing.md) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(option.label).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                                        Text(option.detail).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                                    }
                                    Spacer()
                                    Image(systemName: settings.whoCanWrite == option ? "largecircle.fill.circle" : "circle")
                                        .font(.system(size: 20))
                                }
                                .foregroundStyle(DinizPalette.textPrimary)
                                .padding(.horizontal, DinizSpacing.lg)
                                .frame(minHeight: 60)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityAddTraits(settings.whoCanWrite == option ? .isSelected : [])
                        }
                    }
                    section(String(localized: "LECTURE")) {
                        toggle(
                            String(localized: "Accusés de lecture"),
                            String(localized: "Les autres voient « Vu » sous leurs messages, et toi sous les tiens"),
                            isOn: settings.readReceipts
                        ) { value in
                            var updated = settings
                            updated.readReceipts = value
                            Task { await center.save(updated) }
                        }
                    }
                    section(String(localized: "PROTECTION")) {
                        toggle(
                            String(localized: "Flouter les photos des inconnus"),
                            String(localized: "Une photo reçue en demande reste floutée tant que tu ne l'ouvres pas"),
                            isOn: settings.blurUnknown
                        ) { value in
                            var updated = settings
                            updated.blurUnknown = value
                            Task { await center.save(updated) }
                        }
                    }
                } else if let message = center.settingsMessage {
                    DinizLoadFailure(message) { Task { await center.loadSettings() } }
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 200)
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.sm)
        }
        .background(DinizPalette.background)
        .toolbarRole(.editor)
        .toolbarBackground(.hidden, for: .navigationBar)
        .task { await center.loadSettings() }
    }

    private func section<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                .dinizTracking(2)
                .foregroundStyle(DinizPalette.textSecondary)
            VStack(spacing: 0) { content() }
                .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        }
    }

    private func toggle(_ title: String, _ detail: String, isOn: Bool, onChange: @escaping (Bool) -> Void) -> some View {
        Toggle(isOn: Binding(get: { isOn }, set: onChange)) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                Text(detail).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
            }
            .foregroundStyle(DinizPalette.textPrimary)
        }
        .tint(DinizPalette.aura)
        .padding(.horizontal, DinizSpacing.lg)
        .frame(minHeight: 64)
    }
}
