import Foundation
import DinizDomain
import DinizNetwork
import OpenAPIRuntime

public struct ImportRepositoryLive: ImportRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func importInstagram(archive: URL) async throws -> ImportSummary {
        try await mapUnavailable {
            // Fichier choisi dans Fichiers : accès temporaire, le temps de l'envoi.
            let scoped = archive.startAccessingSecurityScopedResource()
            defer { if scoped { archive.stopAccessingSecurityScopedResource() } }
            let size = Int64(try archive.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0)
            guard size <= ImportSummary.maxArchiveBytes else {
                throw DinizFailure.rejected(String(localized: "Archive trop lourde (plus de 20 Go). Sur Instagram, n'exporte que tes publications, en qualité moyenne, ou année par année."))
            }
            // Lue morceau par morceau pendant l'envoi : une archive de plusieurs Go ne passe jamais en mémoire.
            let file = try FileHandle(forReadingFrom: archive)
            defer { try? file.close() }
            let chunks = AsyncThrowingStream<ArraySlice<UInt8>, any Error> {
                guard let chunk = try file.read(upToCount: 1 << 20), !chunk.isEmpty else { return nil }
                return ArraySlice(chunk)
            }
            let part = Components.Schemas.BodyImportInstagramArchive.file(
                .init(
                    payload: .init(body: HTTPBody(chunks, length: .known(size), iterationBehavior: .single)),
                    filename: archive.lastPathComponent
                )
            )
            switch try await client.importInstagramArchive(body: .multipartForm([part])) {
            case .ok(let response):
                let s = try response.body.json
                return ImportSummary(
                    added: s.added, alreadyImported: s.alreadyImported, unsupported: s.unsupported,
                    postponed: s.postponed ?? 0, postponedReason: s.postponedReason.flatMap { $0.isEmpty ? nil : $0 },
                    items: s.items.map(item)
                )
            case .unauthorized: throw DinizFailure.notSignedIn
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func pending() async throws -> [ImportItem] {
        try await mapUnavailable {
            switch try await client.listImportItems() {
            case .ok(let response): return try response.body.json.map(item)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func publish(_ choices: [ImportChoice]) async throws -> Int {
        try await mapUnavailable {
            let body = choices.map {
                Components.Schemas.ImportChoice(
                    domain: $0.domain?.rawValue ?? "", itemId: $0.itemID, title: $0.title
                )
            }
            switch try await client.publishImportItems(body: .json(.init(choices: body))) {
            case .ok(let response): return try response.body.json.published
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func discard(itemID: String) async throws {
        try await mapUnavailable {
            switch try await client.discardImportItem(path: .init(itemId: itemID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    private func item(_ i: Components.Schemas.ImportItemOut) -> ImportItem {
        ImportItem(
            id: i.id,
            media: WorkMedia(
                kind: i.media.kind == .video ? .video : .image,
                url: URL(string: i.media.url, relativeTo: baseURL)?.absoluteURL ?? baseURL,
                dominantColorHex: i.media.dominantColor
            ),
            caption: i.caption,
            suggestedTitle: i.suggestedTitle,
            takenAt: i.takenAt
        )
    }
}
