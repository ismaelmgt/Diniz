import Foundation
import DinizDomain
import DinizNetwork
import OpenAPIRuntime

public struct WorkRepositoryLive: WorkRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func publish(domain: ArtDomain?, title: String, media: [MediaUpload], credits: [CreditDraft]) async throws {
        try await mapUnavailable {
            var ids: [String] = []
            for upload in media where !upload.isSound { ids.append(try await uploadMedia(upload, with: client)) }
            var soundID = ""
            if let sound = media.first(where: \.isSound) { soundID = try await uploadMedia(sound, with: client) }
            guard let first = ids.first else { throw DinizFailure.rejected(String(localized: "Choisis au moins une photo ou une vidéo.")) }
            let alt = media.first(where: { !$0.isSound })?.altText.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let body = Components.Schemas.ContentCreate(
                altText: alt,
                credits: credits.map { .init(handle: $0.handle, role: $0.role) },
                domain: domain?.rawValue ?? "", extraMediaIds: Array(ids.dropFirst()), mediaId: first,
                soundMediaId: soundID, title: title
            )
            switch try await client.publishContent(body: .json(body)) {
            case .created: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Le texte fait 2 200 caractères au plus."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setSalon(workID: String, domain: ArtDomain?) async throws {
        try await mapUnavailable {
            switch try await client.setContentSalon(
                path: .init(contentId: workID), body: .json(.init(domain: domain?.rawValue ?? ""))
            ) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func update(workID: String, text: String, altText: String?, credits: [CreditDraft]) async throws -> [WorkCredit] {
        try await mapUnavailable {
            let body = Components.Schemas.ContentUpdate(
                altText: altText, credits: credits.map { .init(handle: $0.handle, role: $0.role) }, title: text
            )
            switch try await client.updateContent(path: .init(contentId: workID), body: .json(body)) {
            case .ok(let response):
                return try response.body.json.credits.map { WorkCredit(handle: $0.handle, displayName: $0.displayName, role: $0.role) }
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Vérifie le texte (2 200 caractères au plus) et les crédits."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func delete(workID: String) async throws {
        try await mapUnavailable {
            switch try await client.deleteContent(path: .init(contentId: workID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func remixes(workID: String) async throws -> [RemixLine] {
        try await mapUnavailable {
            switch try await client.listContentRemixes(path: .init(contentId: workID)) {
            case .ok(let response):
                return try response.body.json.map { r in
                    RemixLine(
                        id: r.contentId, title: r.title, thumbnailURL: mediaURL(r.thumbnailUrl, baseURL: baseURL),
                        handle: r.handle, name: r.displayName, createdAt: r.createdAt
                    )
                }
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setRemixOpen(workID: String, open: Bool) async throws {
        try await mapUnavailable {
            switch try await client.setContentRemixOpen(path: .init(contentId: workID), body: .json(.init(open: open))) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func donors(workID: String) async throws -> WorkDonors {
        try await mapUnavailable {
            switch try await client.listWorkDonors(path: .init(contentId: workID)) {
            case .ok(let response):
                let d = try response.body.json
                let line = { (l: Components.Schemas.DonorLine) in WorkDonor(
                    handle: l.handle, displayName: l.displayName, points: l.points,
                    avatarURL: mediaURL(l.avatarUrl, baseURL: baseURL)
                )
                }
                return WorkDonors(gave: d.gave.map(line), took: d.took.map(line), myPoints: d.myPoints)
            default: throw DinizFailure.unavailable
            }
        }
    }

}

/// Envoie un fichier et renvoie l'identifiant du média (partagé par la publication et les battles).
func uploadMedia(_ media: MediaUpload, with client: Client) async throws -> String {
    let part = Components.Schemas.BodyUploadMedia.file(.init(payload: .init(body: HTTPBody(media.data)), filename: media.filename))
    switch try await client.uploadMedia(body: .multipartForm([part])) {
    case .created(let response): return try response.body.json.id
    case .unauthorized: throw DinizFailure.notSignedIn
    case .contentTooLarge(let response): throw DinizFailure.rejected(try response.body.json.message)
    case .unsupportedMediaType(let response): throw DinizFailure.rejected(try response.body.json.message)
    default: throw DinizFailure.unavailable
    }
}
