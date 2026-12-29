import SwiftUI

/// Signaler ou bloquer l'auteur de ce qu'on regarde (le « ••• » d'une story des autres) : la feuille de signalement et
/// le blocage du Profil, fournis une fois par l'app. Sans eux, la story des autres n'a pas de « ••• ».
public struct DinizAccountSafety: Sendable {
    private let makeReport: @MainActor (_ handle: String, _ name: String) -> AnyView
    private let blockAccount: @Sendable (_ handle: String) async -> Bool

    /// - Parameters:
    ///   - block: bloque le compte ; `true` si c'est fait.
    ///   - report: la feuille « Signaler » pour ce compte.
    public init<Sheet: View>(
        block: @escaping @Sendable (_ handle: String) async -> Bool,
        @ViewBuilder report: @escaping @MainActor (_ handle: String, _ name: String) -> Sheet
    ) {
        self.blockAccount = block
        self.makeReport = { AnyView(report($0, $1)) }
    }

    @MainActor
    public func reportSheet(handle: String, name: String) -> AnyView { makeReport(handle, name) }

    public func block(_ handle: String) async -> Bool { await blockAccount(handle) }
}

public extension EnvironmentValues {
    @Entry var dinizAccountSafety: DinizAccountSafety?
}
