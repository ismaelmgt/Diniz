import SwiftUI

/// Un choix d'une `DinizChoiceSheet` : sa phrase, un détail en gris, son icône s'il en a une, et ce qu'il fait.
public struct DinizChoice: Identifiable {
    public let id: String
    let icon: String?
    let title: String
    let detail: String?
    let action: () -> Void

    public init(id: String, icon: String? = nil, title: String, detail: String? = nil, action: @escaping () -> Void) {
        self.id = id
        self.icon = icon
        self.title = title
        self.detail = detail
        self.action = action
    }
}

/// Un choix parmi quelques actions, à la place du menu du système qui monte du bas : ce qu'on fait en titre, une ligne
/// par choix (son icône s'il en a une, sa phrase, un détail en gris), puis Annuler. Toucher un choix referme la feuille.
public struct DinizChoiceSheet<Header: View>: View {
    private let title: String
    private let choices: [DinizChoice]
    private let header: Header
    @Environment(\.dismiss) private var dismiss

    /// - Parameter header: ce qui est concerné, au-dessus du titre (une photo de profil…).
    public init(title: String, choices: [DinizChoice], @ViewBuilder header: () -> Header) {
        self.title = title
        self.choices = choices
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
            VStack(spacing: 0) {
                ForEach(Array(choices.enumerated()), id: \.element.id) { index, choice in
                    row(choice, isFirst: index == 0)
                }
            }
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 14))
            Button { dismiss() } label: {
                Text("Annuler")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizFittedSheet()
    }

    private func row(_ choice: DinizChoice, isFirst: Bool) -> some View {
        Button {
            dismiss()
            choice.action()
        } label: {
            HStack(spacing: DinizSpacing.md) {
                if let icon = choice.icon {
                    Image(systemName: icon)
                        .font(.system(size: 16, weight: .regular))
                        .foregroundStyle(DinizPalette.textSecondary)
                        .frame(width: 24)
                        .accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(choice.title)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(DinizPalette.textPrimary)
                    if let detail = choice.detail, !detail.isEmpty {
                        Text(detail)
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textMuted)
                    }
                }
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, DinizSpacing.lg)
            .padding(.vertical, DinizSpacing.sm)
            .frame(minHeight: 56)
            .contentShape(Rectangle())
            .overlay(alignment: .top) {
                if !isFirst { Rectangle().fill(DinizPalette.border).frame(height: 1).padding(.leading, DinizSpacing.lg) }
            }
        }
        .buttonStyle(.plain)
    }
}

public extension DinizChoiceSheet where Header == EmptyView {
    init(title: String, choices: [DinizChoice]) {
        self.init(title: title, choices: choices) { EmptyView() }
    }
}
