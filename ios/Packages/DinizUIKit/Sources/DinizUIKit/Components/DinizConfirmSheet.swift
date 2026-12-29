import SwiftUI

/// Une confirmation DINIZ, à la place des alertes du système : une feuille à la hauteur de son contenu, avec ce qui va
/// se passer en titre, ses conséquences ligne par ligne (chacune son icône), l'action en grand, puis Annuler.
public struct DinizConfirmSheet<Header: View>: View {
    /// Une conséquence : une icône en trait et une phrase.
    public struct Line: Identifiable {
        public let id: Int
        let icon: String
        let text: String

        public init(_ icon: String, _ text: String, id: Int) {
            self.id = id
            self.icon = icon
            self.text = text
        }
    }

    private let title: String
    private let lines: [Line]
    private let action: String
    private let isDestructive: Bool
    private let showsCancel: Bool
    private let onConfirm: () -> Void
    private let header: Header
    @Environment(\.dismiss) private var dismiss

    /// - Parameters:
    ///   - lines: les conséquences, de la plus importante à la moins importante.
    ///   - isDestructive: l'action efface ou coupe quelque chose (bouton rouge).
    ///   - showsCancel: `false` pour une simple explication, refermée par son seul bouton.
    ///   - header: ce qui est concerné, au-dessus du titre (une photo de profil…).
    public init(
        title: String, lines: [(icon: String, text: String)], action: String, isDestructive: Bool = false,
        showsCancel: Bool = true, onConfirm: @escaping () -> Void = {}, @ViewBuilder header: () -> Header
    ) {
        self.title = title
        self.lines = lines.enumerated().map { Line($0.element.icon, $0.element.text, id: $0.offset) }
        self.action = action
        self.isDestructive = isDestructive
        self.showsCancel = showsCancel
        self.onConfirm = onConfirm
        self.header = header()
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            header
            Text(title)
                .font(DinizFont.interface(22, weight: .bold))
                .dinizTracking(-0.4)
                .foregroundStyle(DinizPalette.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
            if !lines.isEmpty {
                VStack(alignment: .leading, spacing: DinizSpacing.md) {
                    ForEach(lines) { line in
                        HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.md) {
                            Image(systemName: line.icon)
                                .font(.system(size: 15, weight: .regular))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .frame(width: 22)
                                .accessibilityHidden(true)
                            Text(line.text)
                                .font(DinizFont.interface(DinizFontSize.body + 1))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
            }
            VStack(spacing: DinizSpacing.xs) {
                Button {
                    dismiss()
                    onConfirm()
                } label: {
                    Text(action)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(isDestructive ? Color.white : DinizPalette.onPrimary)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Capsule().fill(isDestructive ? DinizPalette.live : DinizPalette.textPrimary))
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                if showsCancel {
                    Button { dismiss() } label: {
                        Text("Annuler")
                            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.top, DinizSpacing.sm)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }
}

public extension DinizConfirmSheet where Header == EmptyView {
    init(
        title: String, lines: [(icon: String, text: String)], action: String, isDestructive: Bool = false,
        showsCancel: Bool = true, onConfirm: @escaping () -> Void = {}
    ) {
        self.init(
            title: title, lines: lines, action: action, isDestructive: isDestructive, showsCancel: showsCancel,
            onConfirm: onConfirm
        ) { EmptyView() }
    }
}
