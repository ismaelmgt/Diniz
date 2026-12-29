import SwiftUI

/// Pastille « Suivre » (plein blanc) / « Suivi » ou « Demandé » (contour), posée sur une œuvre en plein écran.
public struct FollowButton: View {
    private let isFollowing: Bool
    private let isRequested: Bool
    private let action: () -> Void

    /// - Parameter isRequested: demande en attente sur un profil privé.
    public init(isFollowing: Bool, isRequested: Bool = false, action: @escaping () -> Void) {
        self.isFollowing = isFollowing
        self.isRequested = isRequested
        self.action = action
    }

    private var outlined: Bool { isFollowing || isRequested }

    public var body: some View {
        Button(action: action) {
            Text(isFollowing ? String(localized: "Suivi") : (isRequested ? String(localized: "Demandé") : String(localized: "Suivre")))
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .foregroundStyle(outlined ? .white : .black)
                .padding(.horizontal, DinizSpacing.md)
                .frame(height: 30)
                .background {
                    if outlined {
                        Capsule().strokeBorder(.white.opacity(0.7), lineWidth: 1)
                    } else {
                        Capsule().fill(.white)
                    }
                }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(isFollowing ? String(localized: "Se désabonner") : (isRequested ? String(localized: "Retirer la demande") : "S'abonner"))
    }
}
