import Foundation

/// Quelqu'un : son identifiant, son nom, sa photo.
public struct Person: Sendable, Hashable {
    public let handle: String
    public let displayName: String
    /// Photo de profil ; `nil` : les initiales.
    public let avatarURL: URL?

    public init(handle: String, displayName: String, avatarURL: URL? = nil) {
        self.handle = handle
        self.displayName = displayName
        self.avatarURL = avatarURL
    }
}
