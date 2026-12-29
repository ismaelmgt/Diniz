import Foundation

/// Signalements, archive de ses données et suppression du compte.
public protocol SupportRepository: Sendable {
    /// `target` : id de l'œuvre ou identifiant du compte ; vide pour un problème.
    func report(kind: ReportKind, target: String, reason: ReportReason, details: String) async throws -> Report
    func myReports() async throws -> [Report]
    /// Zip de toutes ses données, écrit dans un dossier temporaire.
    func downloadArchive() async throws -> URL
    /// Renvoie la date d'effacement définitif (sauf reconnexion d'ici là).
    func requestDeletion(confirmHandle: String) async throws -> Date
    /// Un texte légal (mentions légales, conditions d'utilisation, confidentialité), gardé sur le serveur.
    func legalText(_ page: LegalPage) async throws -> LegalText
}
