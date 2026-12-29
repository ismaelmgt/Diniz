package app.diniz.core.domain

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** Les onglets de la boîte : Tout, Groupes, Demandes. */
enum class ChatFolder(val value: String) { ALL("all"), GROUPS("groups"), REQUESTS("requests") }

/** À deux ou en groupe ; les anciennes conversations d'équipe d'un projet se lisent encore. */
enum class ChatKind { DIRECT, GROUP, PROJECT }

/** Dans un groupe, qui écrit : son créateur le décide. */
enum class ChatWriteMode(val value: String) {
    /** Le créateur seul ; les membres lisent et donnent leur aura. */
    CREATOR("creator"),

    /** Le créateur et ceux à qui il donne la parole ; les autres peuvent la demander. */
    CHOSEN("chosen"),

    /** Tout le monde : un groupe entre proches. */
    EVERYONE("everyone");

    val label: String
        get() = when (this) {
            CREATOR -> tr("Moi seulement")
            CHOSEN -> tr("Moi et ceux que je choisis")
            EVERYONE -> tr("Tout le monde")
        }

    val detail: String
        get() = when (this) {
            CREATOR -> tr("Les membres lisent et donnent leur aura")
            CHOSEN -> tr("Les membres peuvent demander à écrire")
            EVERYONE -> tr("Un groupe entre proches")
        }
}

/** La place d'un membre dans un groupe : il l'anime, il écrit, ou il lit (et donne son aura aux messages). */
enum class ChatMemberRole(val value: String) { OWNER("owner"), WRITER("writer"), READER("reader") }

/** Ma demande pour écrire dans un groupe animé ; refusée, elle se refait une semaine après. */
enum class ChatWriteAsk(val value: String) { NONE(""), PENDING("pending"), REFUSED("refused") }

/** Texte, photos et vidéos, message vocal, œuvre partagée, ou ligne du système (« Lina a rejoint »). */
enum class ChatMessageKind { TEXT, MEDIA, VOICE, WORK, SYSTEM }

/** Ce qui a été partagé dans une conversation (Détails → Partagés). */
enum class ChatShared(val value: String) { WORKS("works"), MEDIA("media"), LINKS("links") }

/** « Qui peut m'écrire ». */
enum class WhoCanWrite(val value: String) {
    EVERYONE("everyone"), FOLLOWING("following"), NOBODY("nobody");

    val label: String
        get() = when (this) {
            EVERYONE -> tr("Tout le monde")
            FOLLOWING -> tr("Les comptes que je suis")
            NOBODY -> tr("Personne")
        }

    val detail: String
        get() = when (this) {
            EVERYONE -> tr("Ceux que tu ne suis pas arrivent dans Demandes")
            FOLLOWING -> tr("Les autres ne peuvent pas t'écrire")
            NOBODY -> tr("Tu peux toujours écrire aux autres")
        }
}

/** Une personne dans la messagerie. */
data class ChatPerson(val handle: String, val displayName: String, val avatarUrl: String?)

/** [role] : dans un groupe, il l'anime, il écrit, ou il lit. */
data class ChatMember(
    val person: ChatPerson,
    val nickname: String,
    val isMe: Boolean,
    val pending: Boolean,
    val role: ChatMemberRole = ChatMemberRole.WRITER,
)

/** « Vu » : qui a lu, et quand. */
data class ChatRead(val handle: String, val name: String, val readAt: Instant)

/** Le projet d'une conversation d'équipe ; [shootStart] et [shootEnd] : ses dates de tournage (« 2026-01-12 »), vides sinon. */
data class ChatProject(
    val id: String,
    val title: String,
    val kind: String,
    val city: String,
    val coverUrl: String?,
    val shootStart: String = "",
    val shootEnd: String = "",
)

data class ChatConversation(
    val id: String,
    val kind: ChatKind,
    val title: String,
    val subtitle: String,
    val avatars: List<ChatPerson>,
    val project: ChatProject?,
    val members: List<ChatMember>,
    /** Une demande que je n'ai pas encore acceptée. */
    val isRequest: Boolean,
    /** J'ai écrit, l'autre n'a pas encore accepté. */
    val awaiting: Boolean,
    val lastText: String,
    val lastAt: Instant,
    val unread: Int,
    val muted: Boolean,
    val reads: List<ChatRead>,
    val canWrite: Boolean,
    val cannotWrite: String,
    val blockedByMe: Boolean,
    /** Épinglée en haut de ma boîte (trois au plus). */
    val pinned: Boolean,
    /** La couleur de mes bulles (« aube », « nuit », « sable », « ocean ») ; vide : celle de DINIZ. */
    val theme: String = "",
    /** Messages éphémères : leur durée en secondes ; 0 : éteints. */
    val ephemeralSeconds: Int = 0,
    /** À deux : j'ai restreint cette personne (ses messages arrivent dans mes demandes). */
    val restricted: Boolean = false,
    /** Groupe : qui écrit. */
    val writeMode: ChatWriteMode = ChatWriteMode.EVERYONE,
    /** Groupe : je l'ai créé, je l'anime. */
    val isOwner: Boolean = false,
    /** Membres en tout ([members] n'en décrit que les cent premiers). */
    val memberCount: Int = 0,
    /** Groupe animé : ma demande pour écrire. */
    val myWriteAsk: ChatWriteAsk = ChatWriteAsk.NONE,
    /** Groupe que j'anime : les demandes pour écrire qui attendent ma réponse. */
    val writeRequests: Int = 0,
    /** Groupe : quelques mots sur lui ; vide s'il n'en a pas. */
    val about: String = "",
    /** Groupe : sa photo ; null : les initiales de son nom. */
    val photoUrl: String? = null,
) {
    /** L'autre personne d'une conversation à deux. */
    val other: ChatPerson? get() = if (kind == ChatKind.DIRECT) members.firstOrNull { !it.isMe }?.person else null

    /** Un groupe où tout le monde n'écrit pas : son créateur l'anime. */
    val isAnimated: Boolean get() = kind == ChatKind.GROUP && writeMode != ChatWriteMode.EVERYONE

    /** Ceux qui écrivent dans un groupe, le créateur d'abord. */
    val writers: List<ChatMember>
        get() = members.filter { it.role == ChatMemberRole.OWNER } + members.filter { it.role == ChatMemberRole.WRITER && !it.pending }
}

/** Un groupe à créer : son nom, quelques mots, sa photo, et qui y écrit. */
class ChatGroupDraft(
    val title: String,
    val about: String = "",
    val photo: MediaUpload? = null,
    val writeMode: ChatWriteMode = ChatWriteMode.CREATOR,
    val handles: List<String> = emptyList(),
)

/** Une demande pour écrire dans un groupe animé : une phrase, que seul le créateur lit. */
data class ChatWriteRequest(val person: ChatPerson, val sentence: String, val createdAt: Instant)

/** L'aura donnée à un message d'un groupe : elle reste dans le groupe, hors paliers et hors fil. [mine] : de −5 à +5 ; 0 : rien donné. */
data class ChatAura(val total: Int = 0, val mine: Int = 0)

/** [duration] en secondes (vidéo, message vocal). */
data class ChatMedia(
    val id: String,
    val kind: String,
    val url: String?,
    val posterUrl: String?,
    val width: Int,
    val height: Int,
    val blurred: Boolean,
    val duration: Double = 0.0,
    /** Versions plus légères (voir [WorkMedia]) ; null tant qu'elles ne sont pas prêtes. */
    val ecoUrl: String? = null,
    val standardUrl: String? = null,
    val streamUrl: String? = null,
)

data class ChatReply(val id: String, val authorName: String, val preview: String)

data class ChatReaction(val emoji: String, val count: Int, val mine: Boolean)

/** Une œuvre partagée dans une conversation. */
data class ChatWork(
    val id: String,
    val title: String,
    val coverUrl: String?,
    val creatorName: String,
    val available: Boolean,
    val domain: ArtDomain? = null,
    val isVideo: Boolean = false,
    /** En secondes ; 0 pour une photo. */
    val duration: Double = 0.0,
)

data class ChatMessage(
    val id: String,
    val conversationId: String,
    val kind: ChatMessageKind,
    val author: ChatPerson?,
    val isMine: Boolean,
    val text: String,
    val media: List<ChatMedia>,
    val work: ChatWork?,
    val replyTo: ChatReply?,
    val reactions: List<ChatReaction>,
    val forwarded: Boolean,
    val edited: Boolean,
    val ephemeral: Boolean,
    val editable: Boolean,
    val deletable: Boolean,
    val deleteUntil: Instant,
    val createdAt: Instant,
    val aura: ChatAura = ChatAura(),
)

data class ChatSummary(val unread: Int, val requests: Int)

data class ChatSettings(val whoCanWrite: WhoCanWrite, val readReceipts: Boolean, val blurUnknown: Boolean, val blockedCount: Int)

/** Ce qu'annonce le temps réel : seulement « quelque chose a changé ici », le contenu se redemande au serveur. */
sealed interface ChatEvent {
    val conversationId: String

    data class Message(override val conversationId: String, val messageId: String) : ChatEvent
    data class MessageUpdated(override val conversationId: String, val messageId: String) : ChatEvent
    data class MessageDeleted(override val conversationId: String, val messageId: String) : ChatEvent
    data class Read(override val conversationId: String) : ChatEvent
    data class Typing(override val conversationId: String, val handle: String) : ChatEvent
    data class Conversation(override val conversationId: String) : ChatEvent
    data class ConversationDeleted(override val conversationId: String) : ChatEvent
}

interface ChatRepository {
    suspend fun summary(): ChatSummary
    suspend fun conversations(folder: ChatFolder, query: String = ""): List<ChatConversation>
    suspend fun conversation(id: String): ChatConversation
    suspend fun open(handles: List<String>, title: String = ""): ChatConversation
    suspend fun messages(conversationId: String, before: String = "", after: String = ""): List<ChatMessage>
    /** [contentId] : une œuvre partagée. */
    suspend fun send(
        conversationId: String,
        text: String,
        media: List<MediaUpload> = emptyList(),
        replyTo: String = "",
        contentId: String = "",
    ): ChatMessage
    suspend fun edit(messageId: String, text: String): ChatMessage
    suspend fun delete(messageId: String)
    suspend fun react(messageId: String, emoji: String?): ChatMessage
    suspend fun report(messageId: String, reason: ReportReason, details: String = "")
    /** Transférer un message vers d'autres conversations. */
    suspend fun forward(messageId: String, conversationIds: List<String>): List<ChatMessage>
    suspend fun accept(conversationId: String): ChatConversation
    suspend fun refuse(conversationId: String)
    suspend fun remove(conversationId: String)
    suspend fun removeAndBlock(conversationId: String)
    suspend fun pin(conversationId: String, pinned: Boolean): ChatConversation
    suspend fun mute(conversationId: String, muted: Boolean): ChatConversation
    suspend fun setTheme(conversationId: String, theme: String): ChatConversation
    /** 0 : messages éphémères éteints. */
    suspend fun setEphemeral(conversationId: String, seconds: Int): ChatConversation
    suspend fun setTitle(conversationId: String, title: String): ChatConversation
    /** [nickname] vide : son nom revient. */
    suspend fun setNickname(conversationId: String, handle: String, nickname: String): ChatConversation
    suspend fun addMembers(conversationId: String, handles: List<String>): ChatConversation
    suspend fun leave(conversationId: String)
    /** Créer un groupe : sa photo part d'abord, puis le groupe. */
    suspend fun createGroup(draft: ChatGroupDraft): ChatConversation
    /** Qui écrit dans le groupe (son créateur seul le décide). */
    suspend fun setWriteMode(conversationId: String, mode: ChatWriteMode): ChatConversation
    /** Donner la parole à un membre, ou la lui retirer. */
    suspend fun setWriter(conversationId: String, handle: String, canWrite: Boolean): ChatConversation
    /** « Demander à écrire » : une phrase pour le créateur. */
    suspend fun askToWrite(conversationId: String, sentence: String): ChatConversation
    suspend fun writeRequests(conversationId: String): List<ChatWriteRequest>
    /** Répondre à une demande pour écrire ; rend celles qui attendent encore. */
    suspend fun answerWriteRequest(conversationId: String, handle: String, accept: Boolean): List<ChatWriteRequest>
    /** Mon aura sur un message d'un groupe, de −5 à +5 ; null la retire. */
    suspend fun giveAura(messageId: String, points: Int?): ChatMessage
    suspend fun search(conversationId: String, query: String): List<ChatMessage>
    suspend fun shared(conversationId: String, what: ChatShared): List<ChatMessage>
    /** Restreindre (ou non) une personne : ses messages arrivent dans mes demandes, sans qu'elle le sache. */
    suspend fun restrict(handle: String, restricted: Boolean)
    suspend fun settings(): ChatSettings
    suspend fun saveSettings(settings: ChatSettings): ChatSettings
}

/** La connexion temps réel de la messagerie. */
interface ChatLive {
    fun events(): Flow<ChatEvent>
    fun typing(conversationId: String)
}

/** La messagerie, pour les écrans : le dépôt et le temps réel réunis. */
class ManageChats(val repository: ChatRepository, val live: ChatLive)
