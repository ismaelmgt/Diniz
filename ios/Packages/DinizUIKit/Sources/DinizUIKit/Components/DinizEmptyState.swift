import SwiftUI

/// État vide d'une section : icône, phrase courte.
public struct DinizEmptyState: View {
    private let systemImage: String
    private let message: String

    public init(systemImage: String, message: String) {
        self.systemImage = systemImage
        self.message = message
    }

    public var body: some View {
        VStack(spacing: DinizSpacing.sm) {
            Image(systemName: systemImage)
                .font(.system(size: 28))
                .foregroundStyle(DinizPalette.textMuted)
            Text(message)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(DinizSpacing.xl)
    }
}
