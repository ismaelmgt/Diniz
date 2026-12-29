package app.diniz.core.data

import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.ChatShared
import app.diniz.core.network.generated.model.ChatForwardIn
import app.diniz.core.network.generated.model.ChatThemeIn
import app.diniz.core.network.generated.model.ChatEphemeralIn
import app.diniz.core.network.generated.model.ChatTitleIn
import app.diniz.core.network.generated.model.ChatNicknameIn
import app.diniz.core.network.generated.model.ChatMembersIn
import app.diniz.core.domain.ChatAura
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatFolder
import app.diniz.core.domain.ChatGroupDraft
import app.diniz.core.domain.ChatKind
import app.diniz.core.domain.ChatMedia
import app.diniz.core.domain.ChatMember
import app.diniz.core.domain.ChatMemberRole
import app.diniz.core.domain.ChatMessage
import app.diniz.core.domain.ChatMessageKind
import app.diniz.core.domain.ChatPerson
import app.diniz.core.domain.ChatProject
import app.diniz.core.domain.ChatReaction
import app.diniz.core.domain.ChatRead
import app.diniz.core.domain.ChatReply
import app.diniz.core.domain.ChatRepository
import app.diniz.core.domain.ChatSettings
import app.diniz.core.domain.ChatSummary
import app.diniz.core.domain.ChatWork
import app.diniz.core.domain.ChatWriteAsk
import app.diniz.core.domain.ChatWriteMode
import app.diniz.core.domain.ChatWriteRequest
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.ReportReason
import app.diniz.core.domain.WhoCanWrite
import app.diniz.core.domain.tr
import app.diniz.core.network.generated.api.MediasApi
import app.diniz.core.network.generated.api.MessagerieApi
import app.diniz.core.network.generated.model.ChatAuraIn
import app.diniz.core.network.generated.model.ChatConversationOut
import app.diniz.core.network.generated.model.ChatCreateIn
import app.diniz.core.network.generated.model.ChatEditIn
import app.diniz.core.network.generated.model.ChatMessageIn
import app.diniz.core.network.generated.model.ChatMessageOut
import app.diniz.core.network.generated.model.ChatMuteIn
import app.diniz.core.network.generated.model.ChatPinIn
import app.diniz.core.network.generated.model.ChatReactionIn
import app.diniz.core.network.generated.model.ChatReportIn
import app.diniz.core.network.generated.model.ChatSettingsIn
import app.diniz.core.network.generated.model.ChatSettingsOut
import app.diniz.core.network.generated.model.ChatWriteModeIn
import app.diniz.core.network.generated.model.ChatWriteRequestIn
import app.diniz.core.network.generated.model.ChatWriteRequestOut
import app.diniz.core.network.generated.model.ChatWriterIn
import app.diniz.core.network.generated.model.PersonOut
import java.time.Instant
import javax.inject.Inject
import retrofit2.Response
import app.diniz.core.network.generated.model.ChatFolder as ChatFolderOut
import app.diniz.core.network.generated.model.ChatKind as ChatKindOut
import app.diniz.core.network.generated.model.ChatMessageKind as ChatMessageKindOut
import app.diniz.core.network.generated.model.ReportReason as ReportReasonOut
import app.diniz.core.network.generated.model.WhoCanWrite as WhoCanWriteOut
import app.diniz.core.network.generated.model.WriteMode as WriteModeOut

/** La messagerie par l'API : boîte, conversations, messages, réglages. */
class ChatRepositoryLive @Inject constructor(
    private val api: MessagerieApi,
    private val medias: MediasApi,
) : ChatRepository {
    override suspend fun summary(): ChatSummary = mapFailures {
        api.chatSummary().value().let { ChatSummary(it.unread, it.requests) }
    }

    override suspend fun conversations(folder: ChatFolder, query: String): List<ChatConversation> = mapFailures {
        val dto = ChatFolderOut.entries.first { it.value == folder.value }
        api.listConversations(dto, query).value().map { it.toConversation() }
    }

    override suspend fun conversation(id: String): ChatConversation = mapFailures { api.getConversation(id).value().toConversation() }

    override suspend fun open(handles: List<String>, title: String): ChatConversation = mapFailures {
        api.openConversation(ChatCreateIn(handles = handles, title = title)).value().toConversation()
    }

    override suspend fun messages(conversationId: String, before: String, after: String): List<ChatMessage> = mapFailures {
        api.listChatMessages(conversationId, before, after).value().map { it.toMessage() }
    }

    override suspend fun send(conversationId: String, text: String, media: List<MediaUpload>, replyTo: String, contentId: String): ChatMessage = mapFailures {
        val ids = media.map { uploadMedia(medias, it) }
        val body = ChatMessageIn(text = text, mediaIds = ids, replyTo = replyTo, contentId = contentId)
        api.sendChatMessage(conversationId, body).value(success = 201).toMessage()
    }

    override suspend fun edit(messageId: String, text: String): ChatMessage = mapFailures {
        api.editChatMessage(messageId, ChatEditIn(text)).value().toMessage()
    }

    override suspend fun delete(messageId: String) = mapFailures { api.deleteChatMessage(messageId).noContent() }

    override suspend fun react(messageId: String, emoji: String?): ChatMessage = mapFailures {
        val response = if (emoji == null) api.unreactToChatMessage(messageId) else api.reactToChatMessage(messageId, ChatReactionIn(emoji))
        response.value().toMessage()
    }

    override suspend fun report(messageId: String, reason: ReportReason, details: String) = mapFailures {
        val dto = ReportReasonOut.entries.first { it.value == reason.value }
        api.reportChatMessage(messageId, ChatReportIn(reason = dto, details = details)).value(success = 201)
        Unit
    }

    override suspend fun forward(messageId: String, conversationIds: List<String>): List<ChatMessage> = mapFailures {
        api.forwardChatMessage(messageId, ChatForwardIn(conversationIds)).value().map { it.toMessage() }
    }

    override suspend fun accept(conversationId: String): ChatConversation = mapFailures {
        api.acceptChatRequest(conversationId).value().toConversation()
    }

    override suspend fun refuse(conversationId: String) = mapFailures { api.refuseChatRequest(conversationId).noContent() }

    override suspend fun remove(conversationId: String) = mapFailures { api.removeConversation(conversationId).noContent() }

    override suspend fun removeAndBlock(conversationId: String) = mapFailures {
        api.removeConversationAndBlock(conversationId).noContent()
    }

    override suspend fun pin(conversationId: String, pinned: Boolean): ChatConversation = mapFailures {
        api.pinConversation(conversationId, ChatPinIn(pinned)).value().toConversation()
    }

    override suspend fun mute(conversationId: String, muted: Boolean): ChatConversation = mapFailures {
        api.muteConversation(conversationId, ChatMuteIn(muted)).value().toConversation()
    }

    override suspend fun setTheme(conversationId: String, theme: String): ChatConversation = mapFailures {
        api.setConversationTheme(conversationId, ChatThemeIn(theme)).value().toConversation()
    }

    override suspend fun setEphemeral(conversationId: String, seconds: Int): ChatConversation = mapFailures {
        api.setConversationEphemeral(conversationId, ChatEphemeralIn(seconds)).value().toConversation()
    }

    override suspend fun setTitle(conversationId: String, title: String): ChatConversation = mapFailures {
        api.setConversationTitle(conversationId, ChatTitleIn(title)).value().toConversation()
    }

    override suspend fun setNickname(conversationId: String, handle: String, nickname: String): ChatConversation = mapFailures {
        api.setChatNickname(conversationId, handle, ChatNicknameIn(nickname)).value().toConversation()
    }

    override suspend fun addMembers(conversationId: String, handles: List<String>): ChatConversation = mapFailures {
        api.addChatMembers(conversationId, ChatMembersIn(handles)).value().toConversation()
    }

    override suspend fun leave(conversationId: String) = mapFailures { api.leaveChat(conversationId).noContent() }

    // ---------------------------------------------------------------- groupes animés

    override suspend fun createGroup(draft: ChatGroupDraft): ChatConversation = mapFailures {
        val photoId = draft.photo?.let { uploadMedia(medias, it) }.orEmpty()
        val body = ChatCreateIn(
            description = draft.about, handles = draft.handles, photoId = photoId, title = draft.title, writeMode = draft.writeMode.toOut(),
        )
        api.openConversation(body).value().toConversation()
    }

    override suspend fun setWriteMode(conversationId: String, mode: ChatWriteMode): ChatConversation = mapFailures {
        api.setChatWriteMode(conversationId, ChatWriteModeIn(mode.toOut())).value().toConversation()
    }

    override suspend fun setWriter(conversationId: String, handle: String, canWrite: Boolean): ChatConversation = mapFailures {
        api.setChatWriter(conversationId, handle, ChatWriterIn(canWrite)).value().toConversation()
    }

    override suspend fun askToWrite(conversationId: String, sentence: String): ChatConversation = mapFailures {
        api.requestToWriteInChat(conversationId, ChatWriteRequestIn(sentence)).value().toConversation()
    }

    override suspend fun writeRequests(conversationId: String): List<ChatWriteRequest> = mapFailures {
        api.listChatWriteRequests(conversationId).value().map { it.toWriteRequest() }
    }

    override suspend fun answerWriteRequest(conversationId: String, handle: String, accept: Boolean): List<ChatWriteRequest> = mapFailures {
        val response = if (accept) api.acceptChatWriteRequest(conversationId, handle) else api.refuseChatWriteRequest(conversationId, handle)
        response.value().map { it.toWriteRequest() }
    }

    override suspend fun giveAura(messageId: String, points: Int?): ChatMessage = mapFailures {
        val response = if (points == null) api.removeAuraFromChatMessage(messageId) else api.giveAuraToChatMessage(messageId, ChatAuraIn(points))
        response.value().toMessage()
    }

    override suspend fun search(conversationId: String, query: String): List<ChatMessage> = mapFailures {
        api.searchChat(conversationId, query).value().map { it.toMessage() }
    }

    override suspend fun shared(conversationId: String, what: ChatShared): List<ChatMessage> = mapFailures {
        api.chatShared(conversationId, what.value).value().map { it.toMessage() }
    }

    override suspend fun restrict(handle: String, restricted: Boolean) = mapFailures {
        (if (restricted) api.restrictInChat(handle) else api.unrestrictInChat(handle)).noContent()
    }

    override suspend fun settings(): ChatSettings = mapFailures { api.chatSettings().value().toSettings() }

    override suspend fun saveSettings(settings: ChatSettings): ChatSettings = mapFailures {
        val who = WhoCanWriteOut.entries.first { it.value == settings.whoCanWrite.value }
        api.setChatSettings(ChatSettingsIn(blurUnknown = settings.blurUnknown, readReceipts = settings.readReceipts, whoCanWrite = who))
            .value().toSettings()
    }

    private fun <T> Response<T>.value(success: Int = 200): T = when (code()) {
        success -> body() ?: throw DinizFailure.Unavailable
        401 -> throw DinizFailure.NotSignedIn
        403, 404, 409, 422, 429 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Action impossible pour l'instant."))
        else -> throw DinizFailure.Unavailable
    }

    private fun Response<Unit>.noContent() {
        when (code()) {
            204 -> Unit
            401 -> throw DinizFailure.NotSignedIn
            403, 404, 429 -> throw DinizFailure.Rejected(errorMessage() ?: tr("Action impossible pour l'instant."))
            else -> throw DinizFailure.Unavailable
        }
    }
}

private fun PersonOut.toPerson() = ChatPerson(handle, displayName, mediaUrl(avatarUrl))

private fun ChatWriteMode.toOut(): WriteModeOut = WriteModeOut.entries.first { it.value == value }

private fun ChatWriteRequestOut.toWriteRequest() = ChatWriteRequest(person.toPerson(), sentence, Instant.parse(createdAt))

private fun ChatConversationOut.toConversation() = ChatConversation(
    id = id,
    kind = when (kind) {
        ChatKindOut.DIRECT -> ChatKind.DIRECT
        ChatKindOut.GROUP -> ChatKind.GROUP
        ChatKindOut.PROJECT -> ChatKind.PROJECT
    },
    title = title,
    subtitle = subtitle,
    avatars = avatars.map { it.toPerson() },
    project = project.firstOrNull()?.let { ChatProject(it.id, it.title, it.kind, it.city, mediaUrl(it.coverUrl), it.shootStart, it.shootEnd) },
    members = members.map { member ->
        ChatMember(
            member.person.toPerson(), member.nickname, member.isMe, member.pending,
            role = ChatMemberRole.entries.firstOrNull { it.value == member.role?.value } ?: ChatMemberRole.WRITER,
        )
    },
    isRequest = isRequest,
    awaiting = awaiting,
    lastText = lastText,
    lastAt = Instant.parse(lastAt),
    unread = unread,
    muted = muted,
    reads = reads.map { ChatRead(it.handle, it.name, Instant.parse(it.readAt)) },
    canWrite = canWrite,
    cannotWrite = cannotWrite,
    blockedByMe = blockedByMe,
    pinned = pinned ?: false,
    theme = theme,
    ephemeralSeconds = ephemeralSeconds,
    restricted = restricted ?: false,
    writeMode = ChatWriteMode.entries.firstOrNull { it.value == writeMode?.value } ?: ChatWriteMode.EVERYONE,
    isOwner = isOwner ?: false,
    memberCount = memberCount?.takeIf { it > 0 } ?: members.size,
    myWriteAsk = ChatWriteAsk.entries.firstOrNull { it.value == myWriteRequest } ?: ChatWriteAsk.NONE,
    writeRequests = writeRequests ?: 0,
    about = description.orEmpty(),
    photoUrl = mediaUrl(photoUrl),
)

private fun ChatMessageOut.toMessage() = ChatMessage(
    id = id,
    conversationId = conversationId,
    kind = when (kind) {
        ChatMessageKindOut.TEXT -> ChatMessageKind.TEXT
        ChatMessageKindOut.MEDIA -> ChatMessageKind.MEDIA
        ChatMessageKindOut.VOICE -> ChatMessageKind.VOICE
        ChatMessageKindOut.WORK -> ChatMessageKind.WORK
        ChatMessageKindOut.SYSTEM -> ChatMessageKind.SYSTEM
    },
    author = author.firstOrNull()?.toPerson(),
    isMine = isMine,
    text = text,
    media = media.map {
        ChatMedia(
            it.id, it.kind, mediaUrl(it.url), mediaUrl(it.posterUrl), it.width, it.height, it.blurred, it.duration,
            ecoUrl = mediaUrl(it.ecoUrl), standardUrl = mediaUrl(it.standardUrl), streamUrl = mediaUrl(it.streamUrl),
        )
    },
    work = work.firstOrNull()?.let {
        ChatWork(
            it.id, it.title, mediaUrl(it.coverUrl), it.creator.displayName, it.available,
            domain = ArtDomain.entries.firstOrNull { d -> d.name.equals(it.domain, ignoreCase = true) },
            isVideo = it.mediaKind == "video",
            duration = it.duration,
        )
    },
    replyTo = replyTo.firstOrNull()?.let { ChatReply(it.id, it.authorName, it.preview) },
    reactions = reactions.map { ChatReaction(it.emoji, it.count, it.mine) },
    forwarded = forwarded,
    edited = edited,
    ephemeral = ephemeral,
    editable = editable,
    deletable = deletable,
    deleteUntil = Instant.parse(deleteUntil),
    createdAt = Instant.parse(createdAt),
    aura = ChatAura(aura?.total ?: 0, aura?.mine ?: 0),
)

private fun ChatSettingsOut.toSettings() = ChatSettings(
    whoCanWrite = WhoCanWrite.entries.first { it.value == whoCanWrite.value },
    readReceipts = readReceipts,
    blurUnknown = blurUnknown,
    blockedCount = blockedCount,
)
