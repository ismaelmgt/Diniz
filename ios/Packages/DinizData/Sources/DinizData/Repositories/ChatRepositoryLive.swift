import Foundation
import DinizDomain
import DinizNetwork

public struct ChatRepositoryLive: ChatRepository {
    private let client: Client
    private let baseURL: URL

    public init(client: Client, baseURL: URL) {
        self.client = client
        self.baseURL = baseURL
    }

    // MARK: - Boîte de réception

    public func summary() async throws -> ChatSummary {
        try await mapUnavailable {
            switch try await client.chatSummary() {
            case .ok(let response):
                let s = try response.body.json
                return ChatSummary(unread: s.unread, requests: s.requests)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func conversations(folder: ChatFolder, query: String) async throws -> [ChatConversation] {
        try await mapUnavailable {
            let schemaFolder = Components.Schemas.ChatFolder(rawValue: folder.rawValue) ?? .all
            switch try await client.listConversations(query: .init(folder: schemaFolder, q: query)) {
            case .ok(let response): return try response.body.json.map(conversation)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func open(handles: [String], title: String) async throws -> ChatConversation {
        try await mapUnavailable {
            switch try await client.openConversation(body: .json(.init(handles: handles, title: title))) {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func conversation(id: String) async throws -> ChatConversation {
        try await mapUnavailable {
            switch try await client.getConversation(path: .init(conversationId: id)) {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Messages

    public func messages(conversationID: String, before: String, after: String) async throws -> [ChatMessage] {
        try await mapUnavailable {
            let output = try await client.listChatMessages(
                path: .init(conversationId: conversationID), query: .init(before: before, after: after)
            )
            switch output {
            case .ok(let response): return try response.body.json.map(message)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func send(
        conversationID: String, text: String, media: [MediaUpload], contentID: String, replyTo: String
    ) async throws -> ChatMessage {
        try await mapUnavailable {
            var mediaIDs: [String] = []
            for item in media { mediaIDs.append(try await uploadMedia(item, with: client)) }
            let body = Components.Schemas.ChatMessageIn(contentId: contentID, mediaIds: mediaIDs, replyTo: replyTo, text: text)
            switch try await client.sendChatMessage(path: .init(conversationId: conversationID), body: .json(body)) {
            case .created(let response): return message(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func edit(messageID: String, text: String) async throws -> ChatMessage {
        try await mapUnavailable {
            switch try await client.editChatMessage(path: .init(messageId: messageID), body: .json(.init(text: text))) {
            case .ok(let response): return message(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func delete(messageID: String) async throws {
        try await mapUnavailable {
            switch try await client.deleteChatMessage(path: .init(messageId: messageID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func react(messageID: String, emoji: String?) async throws -> ChatMessage {
        try await mapUnavailable {
            if let emoji {
                switch try await client.reactToChatMessage(path: .init(messageId: messageID), body: .json(.init(emoji: emoji))) {
                case .ok(let response): return message(try response.body.json)
                case .unauthorized: throw DinizFailure.notSignedIn
                case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
                case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            }
            switch try await client.unreactToChatMessage(path: .init(messageId: messageID)) {
            case .ok(let response): return message(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func forward(messageID: String, to conversationIDs: [String]) async throws -> [ChatMessage] {
        try await mapUnavailable {
            let output = try await client.forwardChatMessage(
                path: .init(messageId: messageID), body: .json(.init(conversationIds: conversationIDs))
            )
            switch output {
            case .ok(let response): return try response.body.json.map(message)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func report(messageID: String, reason: ReportReason, details: String) async throws {
        try await mapUnavailable {
            let schemaReason = Components.Schemas.ReportReason(rawValue: reason.rawValue) ?? .other
            let output = try await client.reportChatMessage(
                path: .init(messageId: messageID), body: .json(.init(details: details, reason: schemaReason))
            )
            switch output {
            case .created: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Une conversation

    public func accept(conversationID: String) async throws -> ChatConversation {
        try await mapUnavailable {
            switch try await client.acceptChatRequest(path: .init(conversationId: conversationID)) {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func refuse(conversationID: String) async throws {
        try await mapUnavailable {
            switch try await client.refuseChatRequest(path: .init(conversationId: conversationID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func remove(conversationID: String) async throws {
        try await mapUnavailable {
            switch try await client.removeConversation(path: .init(conversationId: conversationID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func removeAndBlock(conversationID: String) async throws {
        try await mapUnavailable {
            switch try await client.removeConversationAndBlock(path: .init(conversationId: conversationID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func mute(conversationID: String, muted: Bool) async throws -> ChatConversation {
        try await mapUnavailable {
            switch try await client.muteConversation(path: .init(conversationId: conversationID), body: .json(.init(muted: muted))) {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func pin(conversationID: String, pinned: Bool) async throws -> ChatConversation {
        try await mapUnavailable {
            switch try await client.pinConversation(path: .init(conversationId: conversationID), body: .json(.init(pinned: pinned))) {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setTheme(conversationID: String, theme: String) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.setConversationTheme(
                path: .init(conversationId: conversationID), body: .json(.init(theme: theme))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setEphemeral(conversationID: String, seconds: Int) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.setConversationEphemeral(
                path: .init(conversationId: conversationID), body: .json(.init(seconds: seconds))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setTitle(conversationID: String, title: String) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.setConversationTitle(
                path: .init(conversationId: conversationID), body: .json(.init(title: title))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setNickname(conversationID: String, handle: String, nickname: String) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.setChatNickname(
                path: .init(conversationId: conversationID, handle: handle), body: .json(.init(nickname: nickname))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func addMembers(conversationID: String, handles: [String]) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.addChatMembers(
                path: .init(conversationId: conversationID), body: .json(.init(handles: handles))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Groupes animés

    public func createGroup(_ draft: ChatGroupDraft) async throws -> ChatConversation {
        try await mapUnavailable {
            var photoID = ""
            if let photo = draft.photo { photoID = try await uploadMedia(photo, with: client) }
            let body = Components.Schemas.ChatCreateIn(
                description: draft.about, handles: draft.handles, photoId: photoID, title: draft.title,
                writeMode: Components.Schemas.WriteMode(rawValue: draft.writeMode.rawValue)
            )
            switch try await client.openConversation(body: .json(body)) {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setWriteMode(conversationID: String, mode: ChatWriteMode) async throws -> ChatConversation {
        try await mapUnavailable {
            let schemaMode = Components.Schemas.WriteMode(rawValue: mode.rawValue) ?? .everyone
            let output = try await client.setChatWriteMode(
                path: .init(conversationId: conversationID), body: .json(.init(writeMode: schemaMode))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setWriter(conversationID: String, handle: String, canWrite: Bool) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.setChatWriter(
                path: .init(conversationId: conversationID, handle: handle), body: .json(.init(canWrite: canWrite))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func askToWrite(conversationID: String, sentence: String) async throws -> ChatConversation {
        try await mapUnavailable {
            let output = try await client.requestToWriteInChat(
                path: .init(conversationId: conversationID), body: .json(.init(sentence: sentence))
            )
            switch output {
            case .ok(let response): return conversation(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func writeRequests(conversationID: String) async throws -> [ChatWriteRequest] {
        try await mapUnavailable {
            switch try await client.listChatWriteRequests(path: .init(conversationId: conversationID)) {
            case .ok(let response): return try response.body.json.map(writeRequest)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func answerWriteRequest(conversationID: String, handle: String, accept: Bool) async throws -> [ChatWriteRequest] {
        try await mapUnavailable {
            if accept {
                switch try await client.acceptChatWriteRequest(path: .init(conversationId: conversationID, handle: handle)) {
                case .ok(let response): return try response.body.json.map(writeRequest)
                case .unauthorized: throw DinizFailure.notSignedIn
                case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            }
            switch try await client.refuseChatWriteRequest(path: .init(conversationId: conversationID, handle: handle)) {
            case .ok(let response): return try response.body.json.map(writeRequest)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func giveAura(messageID: String, points: Int?) async throws -> ChatMessage {
        try await mapUnavailable {
            if let points {
                switch try await client.giveAuraToChatMessage(path: .init(messageId: messageID), body: .json(.init(points: points))) {
                case .ok(let response): return message(try response.body.json)
                case .unauthorized: throw DinizFailure.notSignedIn
                case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
                case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            }
            switch try await client.removeAuraFromChatMessage(path: .init(messageId: messageID)) {
            case .ok(let response): return message(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .tooManyRequests(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func leave(conversationID: String) async throws {
        try await mapUnavailable {
            switch try await client.leaveChat(path: .init(conversationId: conversationID)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func search(conversationID: String, query: String) async throws -> [ChatMessage] {
        try await mapUnavailable {
            switch try await client.searchChat(path: .init(conversationId: conversationID), query: .init(q: query)) {
            case .ok(let response): return try response.body.json.map(message)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func shared(conversationID: String, what: ChatShared) async throws -> [ChatMessage] {
        try await mapUnavailable {
            switch try await client.chatShared(path: .init(conversationId: conversationID), query: .init(what: what.rawValue)) {
            case .ok(let response): return try response.body.json.map(message)
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Réglages

    public func settings() async throws -> ChatSettings {
        try await mapUnavailable {
            switch try await client.chatSettings() {
            case .ok(let response): return settings(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func saveSettings(_ settings: ChatSettings) async throws -> ChatSettings {
        try await mapUnavailable {
            let body = Components.Schemas.ChatSettingsIn(
                blurUnknown: settings.blurUnknown,
                readReceipts: settings.readReceipts,
                whoCanWrite: Components.Schemas.WhoCanWrite(rawValue: settings.whoCanWrite.rawValue) ?? .everyone
            )
            switch try await client.setChatSettings(body: .json(body)) {
            case .ok(let response): return self.settings(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func restrict(handle: String, restricted: Bool) async throws {
        try await mapUnavailable {
            if restricted {
                switch try await client.restrictInChat(path: .init(handle: handle)) {
                case .noContent: return
                case .unauthorized: throw DinizFailure.notSignedIn
                case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
                case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
                default: throw DinizFailure.unavailable
                }
            }
            switch try await client.unrestrictInChat(path: .init(handle: handle)) {
            case .noContent: return
            case .unauthorized: throw DinizFailure.notSignedIn
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    // MARK: - Correspondances

    private func person(_ p: Components.Schemas.PersonOut) -> Person {
        Person(handle: p.handle, displayName: p.displayName, avatarURL: mediaURL(p.avatarUrl, baseURL: baseURL))
    }

    private func writeRequest(_ r: Components.Schemas.ChatWriteRequestOut) -> ChatWriteRequest {
        ChatWriteRequest(person: person(r.person), sentence: r.sentence, createdAt: r.createdAt)
    }

    private func settings(_ s: Components.Schemas.ChatSettingsOut) -> ChatSettings {
        ChatSettings(
            whoCanWrite: WhoCanWrite(rawValue: s.whoCanWrite.rawValue) ?? .everyone,
            readReceipts: s.readReceipts,
            blurUnknown: s.blurUnknown,
            blockedCount: s.blockedCount
        )
    }

    private func conversation(_ c: Components.Schemas.ChatConversationOut) -> ChatConversation {
        ChatConversation(
            id: c.id,
            kind: ChatKind(rawValue: c.kind.rawValue) ?? .direct,
            title: c.title,
            subtitle: c.subtitle,
            avatars: c.avatars.map(person),
            project: c.project.first.map { p in
                ChatProject(
                    id: p.id, title: p.title, kind: p.kind, city: p.city, shootStart: p.shootStart, shootEnd: p.shootEnd,
                    coverURL: mediaURL(p.coverUrl, baseURL: baseURL)
                )
            },
            members: c.members.map { m in
                ChatMember(
                    person: person(m.person), nickname: m.nickname, isMe: m.isMe, pending: m.pending,
                    role: ChatMemberRole(rawValue: m.role?.rawValue ?? "") ?? .writer
                )
            },
            isRequest: c.isRequest,
            awaiting: c.awaiting,
            lastText: c.lastText,
            lastAt: c.lastAt,
            unread: c.unread,
            muted: c.muted,
            theme: c.theme,
            ephemeralSeconds: c.ephemeralSeconds,
            reads: c.reads.map { ChatRead(handle: $0.handle, name: $0.name, readAt: $0.readAt) },
            canWrite: c.canWrite,
            cannotWrite: c.cannotWrite,
            blockedByMe: c.blockedByMe,
            restricted: c.restricted ?? false,
            pinned: c.pinned ?? false,
            writeMode: ChatWriteMode(rawValue: c.writeMode?.rawValue ?? "") ?? .everyone,
            isOwner: c.isOwner ?? false,
            memberCount: c.memberCount ?? c.members.count,
            myWriteAsk: ChatWriteAsk(rawValue: c.myWriteRequest ?? "") ?? .none,
            writeRequests: c.writeRequests ?? 0,
            about: c.description ?? "",
            photoURL: mediaURL(c.photoUrl ?? "", baseURL: baseURL)
        )
    }

    private func message(_ m: Components.Schemas.ChatMessageOut) -> ChatMessage {
        ChatMessage(
            id: m.id,
            conversationID: m.conversationId,
            kind: ChatMessageKind(rawValue: m.kind.rawValue) ?? .text,
            author: m.author.first.map(person),
            isMine: m.isMine,
            text: m.text,
            media: m.media.map { item in
                ChatMedia(
                    id: item.id,
                    kind: ChatMediaKind(rawValue: item.kind) ?? .image,
                    url: mediaURL(item.url, baseURL: baseURL),
                    width: item.width,
                    height: item.height,
                    duration: item.duration,
                    posterURL: mediaURL(item.posterUrl, baseURL: baseURL),
                    dominantColorHex: item.dominantColor,
                    blurred: item.blurred,
                    ecoURL: mediaURL(item.ecoUrl, baseURL: baseURL),
                    standardURL: mediaURL(item.standardUrl, baseURL: baseURL),
                    streamURL: mediaURL(item.streamUrl, baseURL: baseURL)
                )
            },
            work: m.work.first.map { w in
                ChatWork(
                    id: w.id,
                    available: w.available,
                    title: w.title,
                    creator: person(w.creator),
                    domain: ArtDomain(rawValue: w.domain),
                    isVideo: w.mediaKind == "video",
                    coverURL: mediaURL(w.coverUrl, baseURL: baseURL),
                    duration: w.duration
                )
            },
            replyTo: m.replyTo.first.map { ChatReply(id: $0.id, authorName: $0.authorName, preview: $0.preview) },
            reactions: m.reactions.map { ChatReaction(emoji: $0.emoji, count: $0.count, mine: $0.mine) },
            forwarded: m.forwarded,
            edited: m.edited,
            ephemeral: m.ephemeral,
            editable: m.editable,
            deletable: m.deletable,
            deleteUntil: m.deleteUntil,
            createdAt: m.createdAt,
            aura: ChatAura(total: m.aura?.total ?? 0, mine: m.aura?.mine ?? 0)
        )
    }
}
