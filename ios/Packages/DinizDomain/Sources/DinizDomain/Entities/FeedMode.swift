/// Mode du fil Général, et de la galerie d'Infinite. `recent` est le fil chronologique non personnalisé (exigence DSA).
public enum FeedMode: String, CaseIterable, Sendable, Identifiable {
    case pourToi
    case abonnements
    case recent

    public var id: String { rawValue }
}
