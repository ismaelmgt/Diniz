import SwiftUI

/// Donner un nom (une collection…), à la place de l'alerte du système avec un champ : une feuille à la hauteur de son
/// contenu, le titre, le champ déjà prêt à écrire, l'action en grand, puis Annuler. Un glissé vers le bas referme
/// d'abord le clavier, puis la feuille.
public struct DinizNameSheet: View {
    private let title: String
    private let placeholder: String
    private let action: String
    private let onConfirm: (String) -> Void
    @State private var name: String
    @FocusState private var isFocused: Bool
    @Environment(\.dismiss) private var dismiss

    /// - Parameters:
    ///   - initial: le nom actuel, pour renommer ; vide pour créer.
    ///   - onConfirm: reçoit le nom sans les espaces des bords ; jamais appelé avec un nom vide.
    public init(title: String, placeholder: String, initial: String = "", action: String, onConfirm: @escaping (String) -> Void) {
        self.title = title
        self.placeholder = placeholder
        self.action = action
        self.onConfirm = onConfirm
        _name = State(initialValue: initial)
    }

    private var trimmed: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }

    public var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text(title)
                .font(DinizFont.interface(22, weight: .bold))
                .dinizTracking(-0.4)
                .foregroundStyle(DinizPalette.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
            DinizTextField(placeholder, text: $name, kind: .name)
                .focused($isFocused)
                .submitLabel(.done)
                .onSubmit(confirm)
            VStack(spacing: DinizSpacing.xs) {
                Button(action: confirm) {
                    Text(action)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(DinizPalette.onPrimary)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Capsule().fill(DinizPalette.textPrimary))
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .disabled(trimmed.isEmpty)
                .opacity(trimmed.isEmpty ? 0.35 : 1)
                Button { dismiss() } label: {
                    Text("Annuler")
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            .padding(.top, DinizSpacing.sm)
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizFittedSheet()
        .dinizSwipeDownClosesKeyboard()
        .onAppear { isFocused = true }
    }

    private func confirm() {
        let value = trimmed
        guard !value.isEmpty else { return }
        dismiss()
        onConfirm(value)
    }
}
