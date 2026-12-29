import Foundation
import DinizDomain
import DinizNetwork

public struct GenesisRepositoryLive: GenesisRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func mine() async throws -> [GenesisSummary] {
        try await mapUnavailable {
            switch try await client.listMyGeneses() {
            case .ok(let response): return try response.body.json.map(summary)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func create(title: String) async throws -> GenesisSummary {
        try await mapUnavailable {
            switch try await client.createGenesis(body: .json(.init(title: title))) {
            case .created(let response): return summary(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent: throw DinizFailure.rejected(String(localized: "Donne un nom à ton œuvre en cours."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func delete(genesisID: String) async throws {
        try await mapUnavailable {
            switch try await client.deleteGenesis(path: .init(genesisId: genesisID)) {
            case .noContent, .notFound: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func addFragment(genesisID: String, file: GenesisMediaFile, note: String, sound: StorySoundChoice?) async throws -> GenesisFragment {
        let mediaID = try await uploadMedia(MediaUpload(data: file.data, filename: file.filename), with: client)
        return try await mapUnavailable {
            switch try await client.addGenesisFragment(
                path: .init(genesisId: genesisID),
                body: .json(.init(mediaId: mediaID, note: note, soundStart: sound?.start, soundTrackId: sound?.trackID))
            ) {
            case .created(let response): return fragment(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func addSimple(file: GenesisMediaFile, note: String, sound: StorySoundChoice?) async throws -> GenesisFragment {
        let mediaID = try await uploadMedia(MediaUpload(data: file.data, filename: file.filename), with: client)
        return try await mapUnavailable {
            switch try await client.addSimpleStory(
                body: .json(.init(mediaId: mediaID, note: note, soundStart: sound?.start, soundTrackId: sound?.trackID))
            ) {
            case .created(let response): return fragment(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func deleteFragment(id: String) async throws {
        try await mapUnavailable {
            switch try await client.deleteGenesisFragment(path: .init(fragmentId: id)) {
            case .noContent, .notFound: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func attach(genesisID: String, workID: String) async throws {
        try await mapUnavailable {
            switch try await client.attachGenesis(path: .init(genesisId: genesisID), body: .json(.init(contentId: workID))) {
            case .ok: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func rail() async throws -> [GenesisRailEntry] {
        try await mapUnavailable {
            switch try await client.genesisRail() {
            case .ok(let response):
                return try response.body.json.map { entry in
                    GenesisRailEntry(
                        creator: Person(
                            handle: entry.creator.handle, displayName: entry.creator.displayName,
                            avatarURL: mediaURL(entry.creator.avatarUrl, baseURL: baseURL)
                        ),
                        cover: WorkMedia(entry.cover, baseURL: baseURL),
                        fragments: entry.fragments,
                        unseen: entry.unseen,
                        isMe: entry.isMe,
                        lastAt: Self.date(entry.lastAt)
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func fragments(of handle: String) async throws -> [GenesisFragment] {
        try await mapUnavailable {
            switch try await client.creatorGenesisFragments(path: .init(handle: handle)) {
            case .ok(let response): return try response.body.json.map(fragment)
            case .notFound: return []
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func markSeen(fragmentID: String) async throws {
        _ = try? await client.markGenesisFragmentSeen(path: .init(fragmentId: fragmentID))
    }

    public func ofWork(workID: String) async throws -> WorkGenesis? {
        try await mapUnavailable {
            switch try await client.workGenesis(path: .init(contentId: workID)) {
            case .ok(let response):
                let body = try response.body.json
                return WorkGenesis(
                    genesisID: body.genesisId,
                    title: body.title,
                    fragments: body.fragments.map(fragment),
                    firstSealedAt: Self.date(body.firstSealedAt)
                )
            case .notFound: return nil
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Correspondances

    private func summary(_ g: Components.Schemas.GenesisOut) -> GenesisSummary {
        GenesisSummary(
            id: g.id, title: g.title, fragments: g.fragments, workID: g.contentId.isEmpty ? nil : g.contentId,
            lastFragmentAt: Self.date(g.lastFragmentAt)
        )
    }

    private func fragment(_ f: Components.Schemas.FragmentOut) -> GenesisFragment {
        GenesisFragment(
            id: f.id, genesisID: f.genesisId, genesisTitle: f.genesisTitle, media: WorkMedia(f.media, baseURL: baseURL),
            note: f.note, createdAt: Self.date(f.createdAt) ?? .now, day: f.day, index: f.index, total: f.total,
            sealedAt: f.sealed ? Self.date(f.sealedAt) : nil, seen: f.seen,
            sound: f.sound.flatMap { s in
                URL(string: s.url).map { StorySound(title: s.title, artist: s.artist, credit: s.credit, url: $0, start: s.start) }
            }
        )
    }

    /// Une date ISO 8601 du serveur ; `nil` si elle est vide.
    private static func date(_ text: String) -> Date? {
        guard !text.isEmpty else { return nil }
        let precise = ISO8601DateFormatter()
        precise.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return precise.date(from: text) ?? ISO8601DateFormatter().date(from: text)
    }
}
