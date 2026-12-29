import SwiftUI

/// Échec de chargement : message court et bouton « Réessayer ».
public struct DinizLoadFailure: View {
    private let message: String
    private let retry: () -> Void

    public init(_ message: String, retry: @escaping () -> Void) {
        self.message = message
        self.retry = retry
    }

    public var body: some View {
        VStack(spacing: DinizSpacing.md) {
            Text(message)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
            Button(action: retry) {
                Text("Réessayer")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.horizontal, DinizSpacing.lg)
                    .frame(minHeight: 40)
                    .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
            }
            .buttonStyle(.plain)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(DinizSpacing.xxl)
    }
}
