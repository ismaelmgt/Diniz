import Foundation
import DinizDomain
import DinizNetwork
import OpenAPIRuntime

/// Brouillons gardés sur le serveur, envoi des originaux par morceaux, publication sûre et programmation.
public struct PublicationRepositoryLive: PublicationRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    public func filters() async throws -> [FilterPreset] {
        try await mapUnavailable {
            switch try await client.listFilters() {
            case .ok(let response):
                return try response.body.json.map {
                    FilterPreset(name: $0.name, version: $0.version, adjust: $0.adjust.additionalProperties, mono: $0.mono, family: $0.family ?? "")
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func libraryTracks(query: String, mood: String, source: String) async throws -> [LibraryTrack] {
        try await mapUnavailable {
            switch try await client.listLibraryTracks(query: .init(q: query, mood: mood, limit: 40, source: source)) {
            case .ok(let response):
                return try response.body.json.map {
                    LibraryTrack(
                        id: $0.id, title: $0.title, artist: $0.artist, licenseLabel: $0.licenseLabel, credit: $0.credit,
                        duration: $0.duration, genre: $0.genre, source: $0.source, url: URL(string: $0.url),
                        sourceURL: URL(string: $0.sourceUrl)
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func musicSources() async throws -> [MusicSource] {
        try await mapUnavailable {
            switch try await client.listMusicSources() {
            case .ok(let response): return try response.body.json.map { MusicSource(id: $0.id, name: $0.name) }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func listenURL(trackID: String) async throws -> URL? {
        try await mapUnavailable {
            switch try await client.getMusicTrackListen(path: .init(trackId: trackID)) {
            case .ok(let response): return URL(string: try response.body.json.url)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func libraryMoods() async throws -> [String] {
        try await mapUnavailable {
            switch try await client.listLibraryMoods() {
            case .ok(let response): return try response.body.json
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Les sons à soi, les Mentions

    public func sounds(query: String, sort: SoundCard.Sort) async throws -> [SoundCard] {
        try await mapUnavailable {
            switch try await client.listSounds(query: .init(q: query, sort: .init(rawValue: sort.rawValue) ?? .populaires, limit: 40)) {
            case .ok(let response):
                return try response.body.json.map {
                    SoundCard(
                        id: $0.id, name: $0.name, authorHandle: $0.authorHandle,
                        authorAvatarURL: mediaURL($0.authorAvatarUrl ?? "", baseURL: baseURL), url: mediaURL($0.url, baseURL: baseURL),
                        duration: $0.duration ?? 0, uses: $0.uses ?? 0, coverURL: mediaURL($0.coverUrl ?? "", baseURL: baseURL),
                        isTrack: $0.isTrack ?? false
                    )
                }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sound(id: String) async throws -> DinizSound {
        try await mapUnavailable {
            switch try await client.getSound(path: .init(soundId: id)) {
            case .ok(let response): return sound(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func updateSound(id: String, isOpen: Bool, name: String) async throws -> DinizSound {
        try await mapUnavailable {
            switch try await client.updateSound(path: .init(soundId: id), body: .json(.init(isOpen: isOpen, name: name))) {
            case .ok(let response): return sound(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func reportSound(id: String, details: String) async throws {
        try await mapUnavailable {
            switch try await client.createReport(body: .json(.init(details: details, kind: .sound, reason: .rights, target: id))) {
            case .created: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func mentions() async throws -> Mentions {
        try await mapUnavailable {
            switch try await client.listMentions() {
            case .ok(let response):
                let out = try response.body.json
                return Mentions(
                    items: out.items.map {
                        Mention(
                            id: $0.id, kind: Mention.Kind(rawValue: $0.kind.rawValue) ?? .credit, contentID: $0.contentId,
                            title: $0.title, thumbnailURL: mediaURL($0.thumbnailUrl, baseURL: baseURL), byHandle: $0.byHandle,
                            byName: $0.byName, detail: $0.detail, soundID: $0.soundId ?? "", soundOpen: $0.soundOpen ?? true,
                            pending: $0.pending ?? false, isNew: $0.isNew ?? false, createdAt: $0.createdAt
                        )
                    },
                    unseen: out.unseen
                )
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func markMentionsSeen() async throws {
        try await mapUnavailable {
            switch try await client.markMentionsSeen() {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func detachMention(kind: Mention.Kind, contentID: String) async throws {
        try await mapUnavailable {
            let body = Components.Schemas.MentionDetach(contentId: contentID, kind: .init(rawValue: kind.rawValue) ?? .credit)
            switch try await client.detachMention(body: .json(body)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func answerCredit(id: String, accept: Bool) async throws {
        try await mapUnavailable {
            if accept {
                switch try await client.confirmCredit(path: .init(creditId: id)) {
                case .noContent: return
                case .unauthorized: throw DinizFailure.notSignedIn
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            } else {
                switch try await client.declineCredit(path: .init(creditId: id)) {
                case .noContent: return
                case .unauthorized: throw DinizFailure.notSignedIn
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            }
        }
    }

    private func sound(_ out: Components.Schemas.SoundOut) -> DinizSound {
        DinizSound(
            id: out.id, name: out.name, authorHandle: out.authorHandle, authorName: out.authorName,
            authorAvatarURL: mediaURL(out.authorAvatarUrl ?? "", baseURL: baseURL), url: mediaURL(out.url, baseURL: baseURL),
            duration: out.duration ?? 0, isOpen: out.isOpen, isMine: out.isMine, originID: out.originId,
            works: out.works.map { Work(sounding: $0.content, creator: $0.creatorName, handle: $0.creatorHandle, baseURL: baseURL) },
            uses: out.uses ?? 0, coverURL: mediaURL(out.coverUrl ?? "", baseURL: baseURL), isTrack: out.isTrack ?? false
        )
    }

    public func drafts() async throws -> [PublicationDraft] {
        try await mapUnavailable {
            switch try await client.listMyDrafts() {
            case .ok(let response): return try response.body.json.map { draft($0) }
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func draft(id: String) async throws -> PublicationDraft {
        try await mapUnavailable {
            switch try await client.getDraft(path: .init(draftId: id)) {
            case .ok(let response): return draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func startRemix(contentID: String) async throws -> PublicationDraft {
        try await mapUnavailable {
            switch try await client.startRemix(body: .json(.init(contentId: contentID))) {
            case .created(let response): return draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .tooManyRequests: throw DinizFailure.rejected(String(localized: "Doucement : réessaie dans quelques minutes."))
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func save(_ draft: PublicationDraft) async throws -> PublicationDraft {
        let body = Components.Schemas.DraftIn(
            altText: draft.altText,
            aspect: .init(rawValue: draft.aspect.rawValue),
            battleId: draft.battleID,
            battleOpen: draft.battleOpen,
            credits: draft.credits.map { .init(handle: $0.handle, role: $0.role) },
            habillage: draft.habillage?.rawValue ?? "",
            media: draft.media.map { .init(edit: edit($0.edit), uploadId: $0.uploadID) },
            montage: montage(draft.montage),
            page: draft.page.map(page),
            pages: draft.pages.map(page),
            projectId: draft.projectID,
            remixOpen: draft.remixOpen,
            replyTo: draft.replyTo,
            salon: draft.salon?.rawValue ?? "",
            soundLength: draft.soundLength,
            soundName: draft.soundName,
            soundOpen: draft.soundOpen,
            soundStart: draft.soundStart,
            soundTrackId: draft.soundTrackID,
            soundUploadId: draft.soundUploadID,
            text: draft.text,
            version: draft.version
        )
        do {
            switch try await client.saveDraft(path: .init(draftId: draft.id), body: .json(body)) {
            case .ok(let response): return self.draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .conflict: throw DraftConflict()
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        } catch let conflict as DraftConflict {
            throw conflict
        } catch let failure as DinizFailure {
            throw failure
        } catch {
            throw DinizFailure.unavailable
        }
    }

    public func delete(draftID: String) async throws {
        try await mapUnavailable {
            switch try await client.deleteDraft(path: .init(draftId: draftID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func publish(draftID: String, key: String) async throws -> PublicationDraft {
        try await mapUnavailable {
            switch try await client.publishDraft(path: .init(draftId: draftID), body: .json(.init(key: key))) {
            case .ok(let response): return draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func schedule(draftID: String, at: Date) async throws -> PublicationDraft {
        try await mapUnavailable {
            switch try await client.scheduleDraft(path: .init(draftId: draftID), body: .json(.init(at: at))) {
            case .ok(let response): return draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .conflict(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func unschedule(draftID: String) async throws -> PublicationDraft {
        try await mapUnavailable {
            switch try await client.unscheduleDraft(path: .init(draftId: draftID)) {
            case .ok(let response): return draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func retry(draftID: String) async throws -> PublicationDraft {
        try await mapUnavailable {
            switch try await client.retryDraft(path: .init(draftId: draftID)) {
            case .ok(let response): return draft(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func startUpload(mime: String, size: Int, sha256: String) async throws -> UploadTicket {
        try await mapUnavailable {
            switch try await client.startUpload(body: .json(.init(mime: mime, sha256: sha256, size: size))) {
            case .created(let response): return ticket(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .contentTooLarge(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unsupportedMediaType(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func uploadStatus(id: String) async throws -> UploadTicket {
        try await mapUnavailable {
            switch try await client.getUpload(path: .init(uploadId: id)) {
            case .ok(let response): return ticket(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func sendChunk(uploadID: String, offset: Int, data: Data) async throws -> UploadTicket {
        try await mapUnavailable {
            switch try await client.sendUploadChunk(
                path: .init(uploadId: uploadID), query: .init(offset: offset), body: .binary(HTTPBody(data))
            ) {
            case .ok(let response): return ticket(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            // Le serveur n'a pas reçu ce qu'on croyait : on lui redemande où reprendre.
            case .conflict: return try await uploadStatus(id: uploadID)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func completeUpload(id: String) async throws -> UploadTicket {
        try await mapUnavailable {
            switch try await client.completeUpload(path: .init(uploadId: id)) {
            case .ok(let response): return ticket(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .unsupportedMediaType(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Correspondances

    private func edit(_ edit: MediaEdit) -> Components.Schemas.MediaEdit {
        Components.Schemas.MediaEdit(
            adjust: .init(additionalProperties: edit.adjust),
            corners: edit.corners,
            coverTime: edit.coverTime,
            crop: .init(h: edit.crop.h, w: edit.crop.w, x: edit.crop.x, y: edit.crop.y),
            fadeIn: edit.fadeIn,
            fadeOut: edit.fadeOut,
            filter: edit.filter,
            filterVersion: edit.filterVersion,
            intensity: edit.intensity,
            mirror: edit.mirror,
            neutral: edit.neutral,
            quarterTurns: edit.quarterTurns,
            speed: edit.speed,
            straighten: edit.straighten,
            texts: edit.texts.map(\.payload),
            trimEnd: edit.trimEnd,
            trimStart: edit.trimStart,
            volume: edit.volume
        )
    }

    private func montage(_ montage: Montage) -> Components.Schemas.Montage {
        Components.Schemas.Montage(
            clipLane: .init(ducked: montage.clipLane.ducked, muted: montage.clipLane.muted, volume: montage.clipLane.volume),
            clips: montage.clips.map { .init(edit: edit($0.edit), photoDuration: $0.photoDuration, uploadId: $0.uploadID) },
            lanes: montage.lanes.map { .init(ducked: $0.ducked, muted: $0.muted, volume: $0.volume) },
            layers: montage.layers.map {
                .init(
                    edit: edit($0.edit), end: $0.end, rotation: $0.rotation, start: $0.start, uploadId: $0.uploadID,
                    width: $0.width, x: $0.x, y: $0.y
                )
            },
            soundFadeIn: montage.soundFadeIn,
            soundFadeOut: montage.soundFadeOut,
            soundStart: montage.soundStart,
            soundVolume: montage.soundVolume,
            sounds: montage.sounds.map {
                .init(
                    fadeIn: $0.fadeIn, fadeOut: $0.fadeOut, lane: $0.lane, length: $0.length, offset: $0.offset, soundId: $0.soundID,
                    start: $0.start, trackId: $0.trackID, uploadId: $0.uploadID, volume: $0.volume
                )
            },
            texts: montage.texts.map {
                .init(
                    align: .init(rawValue: $0.align.rawValue), color: $0.color, end: $0.end, font: .init(rawValue: $0.font.rawValue),
                    rotation: $0.rotation, size: $0.size, start: $0.start, style: .init(rawValue: $0.style.rawValue),
                    text: $0.text, x: $0.x, y: $0.y
                )
            }
        )
    }

    private func montage(_ out: Components.Schemas.Montage?) -> Montage {
        guard let out else { return Montage() }
        return Montage(
            clips: (out.clips ?? []).map {
                Montage.Clip(uploadID: $0.uploadId, edit: $0.edit.map(mediaEdit) ?? MediaEdit(), photoDuration: $0.photoDuration ?? Montage.photoDuration)
            },
            layers: (out.layers ?? []).map {
                .init(
                    uploadID: $0.uploadId, edit: $0.edit.map(mediaEdit) ?? MediaEdit(), start: $0.start, end: $0.end,
                    x: $0.x ?? 0.5, y: $0.y ?? 0.5, width: $0.width ?? 0.4, rotation: $0.rotation ?? 0
                )
            },
            texts: (out.texts ?? []).map {
                TextLayer(
                    text: $0.text, style: TextLayer.Style(rawValue: $0.style?.rawValue ?? "titre") ?? .titre,
                    color: $0.color ?? "#FFFFFF", x: $0.x ?? 0.5, y: $0.y ?? 0.5, size: $0.size ?? 0.08,
                    rotation: $0.rotation ?? 0, start: $0.start ?? 0, end: $0.end ?? 0,
                    font: TextLayer.Font(rawValue: $0.font?.rawValue ?? "") ?? .auto,
                    align: TextLayer.Align(rawValue: $0.align?.rawValue ?? "center") ?? .center
                )
            },
            soundStart: out.soundStart ?? 0,
            soundVolume: out.soundVolume ?? 100,
            soundFadeIn: out.soundFadeIn ?? 0,
            soundFadeOut: out.soundFadeOut ?? 0,
            sounds: (out.sounds ?? []).map {
                Montage.Sound(
                    uploadID: $0.uploadId ?? "", trackID: $0.trackId ?? "", soundID: $0.soundId ?? "", start: $0.start ?? 0,
                    offset: $0.offset ?? 0,
                    length: $0.length ?? 0,
                    volume: $0.volume ?? 100, fadeIn: $0.fadeIn ?? 0, fadeOut: $0.fadeOut ?? 0, lane: $0.lane ?? 0
                )
            },
            lanes: (out.lanes ?? []).map { Montage.SoundLane(volume: $0.volume ?? 100, muted: $0.muted ?? false, ducked: $0.ducked ?? false) },
            clipLane: out.clipLane.map { Montage.SoundLane(volume: $0.volume ?? 100, muted: $0.muted ?? false, ducked: $0.ducked ?? false) }
                ?? Montage.SoundLane()
        )
    }

    private func mediaEdit(_ edit: Components.Schemas.MediaEdit) -> MediaEdit {
        MediaEdit(
            filter: edit.filter ?? "",
            filterVersion: edit.filterVersion ?? 1,
            intensity: edit.intensity ?? 100,
            adjust: edit.adjust?.additionalProperties ?? [:],
            crop: edit.crop.map { MediaEdit.Crop(x: $0.x, y: $0.y, w: $0.w, h: $0.h) } ?? .full,
            quarterTurns: edit.quarterTurns ?? 0,
            straighten: edit.straighten ?? 0,
            mirror: edit.mirror ?? false,
            trimStart: edit.trimStart ?? 0,
            trimEnd: edit.trimEnd ?? 0,
            speed: edit.speed ?? 1,
            volume: edit.volume ?? 100,
            coverTime: edit.coverTime ?? 0,
            texts: (edit.texts ?? []).map(TextLayer.init),
            fadeIn: edit.fadeIn ?? 0,
            fadeOut: edit.fadeOut ?? 0,
            corners: edit.corners ?? [],
            neutral: edit.neutral ?? false
        )
    }

    private func draft(_ out: Components.Schemas.DraftOut) -> PublicationDraft {
        var draft = PublicationDraft(
            id: out.id,
            state: DraftState(rawValue: out.state.rawValue) ?? .brouillon,
            version: out.version,
            text: out.text,
            salon: ArtDomain(rawValue: out.salon),
            altText: out.altText,
            aspect: PublicationAspect(rawValue: out.aspect) ?? .original,
            media: out.media.map {
                DraftMediaRef(
                    uploadID: $0.uploadId, edit: mediaEdit($0.edit), ready: $0.ready,
                    url: $0.url.isEmpty ? nil : URL(string: $0.url, relativeTo: baseURL)?.absoluteURL, kind: $0.kind
                )
            },
            soundUploadID: out.soundUploadId,
            habillage: Habillage(rawValue: out.habillage),
            credits: out.credits.map { CreditDraft(handle: $0.handle, role: $0.role) },
            scheduledAt: out.scheduledAt.isEmpty ? nil : ISO8601DateFormatter.flexible.date(from: out.scheduledAt),
            failure: out.failure,
            contentID: out.contentId,
            updatedAt: out.updatedAt,
            replyTo: out.replyTo,
            projectID: out.projectId ?? "",
            montage: montage(out.montage),
            soundTrackID: out.soundTrackId ?? "",
            soundStart: out.soundStart ?? 0,
            soundLength: out.soundLength ?? 60,
            soundName: out.soundName ?? "",
            soundOpen: out.soundOpen ?? true,
            battleID: out.battleId ?? "",
            page: out.page.map(page),
            pages: (out.pages ?? []).map(page),
            remixOpen: out.remixOpen ?? true,
            battleOpen: out.battleOpen ?? true,
            remixOf: out.remixOf.map(RemixOrigin.init)
        )
        draft.soundFileURLs = Dictionary(
            (out.soundFiles ?? []).compactMap { file in
                file.url.isEmpty ? nil : URL(string: file.url, relativeTo: baseURL).map { (file.uploadId, $0.absoluteURL) }
            },
            uniquingKeysWith: { first, _ in first }
        )
        return draft
    }

    private func page(_ page: TextPage) -> Components.Schemas.PageIn {
        Components.Schemas.PageIn(
            body: page.body, heading: page.heading, layout: .init(rawValue: page.layout.rawValue), paper: page.paperHex
        )
    }

    private func page(_ out: Components.Schemas.PageIn) -> TextPage {
        TextPage(
            layout: out.layout.flatMap { TextPage.Layout(rawValue: $0.rawValue) } ?? .page,
            paper: TextPage.paper(hex: out.paper ?? ""),
            heading: out.heading ?? "",
            body: out.body ?? ""
        )
    }

    private func ticket(_ out: Components.Schemas.UploadOut) -> UploadTicket {
        UploadTicket(
            id: out.id, state: UploadTicket.State(rawValue: out.state.rawValue) ?? .sending, received: out.received,
            size: out.size, chunkSize: out.chunkSize, mediaID: out.mediaId, failure: out.failure
        )
    }
    // MARK: - Protection des œuvres

    public func protection() async throws -> WorkProtection {
        try await mapUnavailable {
            switch try await client.getWorkProtection() {
            case .ok(let response): return protection(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setProtection(enabled: Bool) async throws -> WorkProtection {
        try await mapUnavailable {
            switch try await client.setWorkProtection(body: .json(.init(enabled: enabled))) {
            case .ok(let response): return protection(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func protectPublishedWorks() async throws -> WorkProtection {
        try await mapUnavailable {
            switch try await client.protectPublishedWorks() {
            case .ok(let response): return protection(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func protectedWorks() async throws -> [ProtectedWork] {
        try await mapUnavailable {
            switch try await client.listProtectedWorks() {
            case .ok(let response): return try response.body.json.works.map(protectedWork)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func protection(contentID: String) async throws -> ProtectedWork {
        try await mapUnavailable {
            switch try await client.getWorkProtectionState(path: .init(contentId: contentID)) {
            case .ok(let response): return protectedWork(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func checkFile(sha256: String) async throws -> FileCheck {
        try await mapUnavailable {
            switch try await client.checkProtectedFile(path: .init(sha256: sha256)) {
            case .ok(let response):
                let out = try response.body.json
                return FileCheck(
                    sha256: out.sha256, isRegistered: out.registered,
                    registeredAt: out.registeredAt.isEmpty ? nil : ISO8601DateFormatter.flexible.date(from: out.registeredAt),
                    isMine: out.mine, contentID: out.contentId, title: out.title, creatorHandle: out.creatorHandle,
                    creatorName: out.creatorName
                )
            case .unauthorized: throw DinizFailure.notSignedIn
            case .unprocessableContent(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    private func protection(_ out: Components.Schemas.ProtectionOut) -> WorkProtection {
        WorkProtection(
            isAvailable: out.available, isEnabled: out.enabled, registered: out.registered, pending: out.pending,
            unprotected: out.unprotected
        )
    }

    private func protectedWork(_ out: Components.Schemas.ProtectedWorkOut) -> ProtectedWork {
        ProtectedWork(
            contentID: out.contentId, title: out.title, state: ProtectedWork.State(rawValue: out.state.rawValue) ?? .pending,
            registeredAt: out.registeredAt.isEmpty ? nil : ISO8601DateFormatter.flexible.date(from: out.registeredAt),
            fingerprints: out.files.map(\.sha256)
        )
    }

}

extension ISO8601DateFormatter {
    /// Dates du serveur, avec ou sans fractions de seconde.
    static let flexible: Flexible = Flexible()

    struct Flexible: Sendable {
        func date(from text: String) -> Date? {
            let fractional = ISO8601DateFormatter()
            fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
            return fractional.date(from: text) ?? ISO8601DateFormatter().date(from: text)
        }
    }

}
