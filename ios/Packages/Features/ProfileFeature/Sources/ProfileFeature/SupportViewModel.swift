import Foundation
import Observation
import DinizDomain

/// Aide et signalement, Mes données, Supprimer le compte.
@MainActor
@Observable
public final class SupportViewModel {
    public private(set) var reports: [Report] = []
    public private(set) var archiveURL: URL?
    public private(set) var isPreparingArchive = false
    public private(set) var isDeleting = false
    public private(set) var message: String?
    /// Taille du cache local (vidéos et images déjà vues), en octets.
    public private(set) var cacheBytes: Int64 = 0

    private let sendReport: SendReport
    private let loadMyReports: LoadMyReports
    private let downloadMyArchive: DownloadMyArchive
    private let deleteMyAccount: DeleteMyAccount
    private let loadLegalText: LoadLegalText?
    /// Compte supprimé : l'app revient à l'écran d'accueil.
    var onDeleted: @MainActor () -> Void = {}

    public init(
        sendReport: SendReport, loadMyReports: LoadMyReports, downloadMyArchive: DownloadMyArchive,
        deleteMyAccount: DeleteMyAccount, loadLegalText: LoadLegalText? = nil
    ) {
        self.loadLegalText = loadLegalText
        self.sendReport = sendReport
        self.loadMyReports = loadMyReports
        self.downloadMyArchive = downloadMyArchive
        self.deleteMyAccount = deleteMyAccount
    }

    public var reporter: Reporter { Reporter(sendReport: sendReport) }

    /// Un texte légal ; nil si le serveur ne répond pas.
    func legalText(_ page: LegalPage) async -> LegalText? {
        try? await loadLegalText?(page)
    }

    public func loadReports() async {
        reports = (try? await loadMyReports()) ?? reports
    }

    public func prepareArchive() async {
        isPreparingArchive = true
        message = nil
        defer { isPreparingArchive = false }
        do {
            archiveURL = try await downloadMyArchive()
        } catch {
            message = String(localized: "L'archive n'a pas pu être préparée. Réessaie dans un instant.")
        }
    }

    public func deleteAccount(confirmHandle: String) async {
        isDeleting = true
        message = nil
        defer { isDeleting = false }
        do {
            _ = try await deleteMyAccount(confirmHandle: confirmHandle)
            onDeleted()
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "La suppression n'a pas pu être demandée. Réessaie dans un instant.")
        }
    }

    public func measureCache() {
        cacheBytes = Int64(URLCache.shared.currentDiskUsage) + Self.size(of: Self.cacheFolders)
    }

    public func clearCache() {
        URLCache.shared.removeAllCachedResponses()
        let files = FileManager.default
        for folder in Self.cacheFolders {
            for item in (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] {
                try? files.removeItem(at: item)
            }
        }
        measureCache()
    }

    private static var cacheFolders: [URL] {
        [FileManager.default.temporaryDirectory] + FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)
    }

    private static func size(of folders: [URL]) -> Int64 {
        var total: Int64 = 0
        for folder in folders {
            let items = FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.fileSizeKey])
            while let url = items?.nextObject() as? URL {
                total += Int64((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0)
            }
        }
        return total
    }
}

/// Envoi d'un signalement, partagé par la fiche « i », le profil d'un créateur et l'aide.
public struct Reporter: Sendable {
    let sendReport: SendReport

    public init(sendReport: SendReport) { self.sendReport = sendReport }

    /// Renvoie `nil` si c'est envoyé, sinon le message à afficher.
    func send(kind: ReportKind, target: String, reason: ReportReason, details: String) async -> String? {
        do {
            _ = try await sendReport(kind: kind, target: target, reason: reason, details: details)
            return nil
        } catch DinizFailure.rejected(let reason) {
            return reason
        } catch {
            return String(localized: "Le signalement n'est pas parti. Réessaie dans un instant.")
        }
    }
}
