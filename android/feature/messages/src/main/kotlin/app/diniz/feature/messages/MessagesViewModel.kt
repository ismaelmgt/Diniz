package app.diniz.feature.messages

import app.diniz.core.domain.BlockCreator
import app.diniz.core.domain.SendReport
import app.diniz.core.domain.ReportKind
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.diniz.core.domain.ChatConversation
import app.diniz.core.domain.ChatEvent
import app.diniz.core.domain.ChatFolder
import app.diniz.core.domain.ChatGroupDraft
import app.diniz.core.domain.ChatShared
import app.diniz.core.domain.ChatMessage
import app.diniz.core.domain.ChatSettings
import app.diniz.core.domain.ChatSummary
import app.diniz.core.domain.ChatWriteMode
import app.diniz.core.domain.ChatWriteRequest
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.LoadState
import app.diniz.core.domain.ManageChats
import app.diniz.core.domain.MediaUpload
import app.diniz.core.domain.ReportReason
import app.diniz.core.domain.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** La boîte : ses onglets, la recherche, le chiffre des demandes, et une ligne d'avis quand une action échoue. */
data class InboxState(
    val folder: ChatFolder = ChatFolder.ALL,
    val query: String = "",
    val lists: Map<ChatFolder, List<ChatConversation>> = emptyMap(),
    val loadStates: Map<ChatFolder, LoadState> = emptyMap(),
    val summary: ChatSummary = ChatSummary(0, 0),
    val notice: String? = null,
    val settings: ChatSettings? = null,
    val settingsMessage: String? = null,
)

/** La conversation ouverte : ses messages, le brouillon, la réponse ou la modification en cours. */
data class ThreadState(
    val id: String,
    val conversation: ChatConversation? = null,
    val messages: List<ChatMessage> = emptyList(),
    val loadState: LoadState = LoadState.LOADING,
    val draft: String = "",
    val replyTo: ChatMessage? = null,
    val editing: ChatMessage? = null,
    val isSending: Boolean = false,
    val notice: String? = null,
    /** Ceux qui écrivent en ce moment (noms affichés). */
    val typing: List<String> = emptyList(),
    /** D'autres messages plus anciens restent à charger (pages de 50, en remontant). */
    val hasEarlier: Boolean = true,
    val loadingEarlier: Boolean = false,
    /** Groupe que j'anime : ceux qui demandent à écrire, avec leur phrase. */
    val writeRequests: List<ChatWriteRequest> = emptyList(),
)

/**
 * La messagerie de l'app : la boîte, la conversation ouverte, et le temps réel qui les tient à jour. Une seule pour
 * toute l'app (posée au niveau de l'écran racine).
 */
@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val chats: ManageChats,
    private val blockCreator: BlockCreator,
    private val sendReport: SendReport,
) : ViewModel() {
    private val repository = chats.repository
    private val _inbox = MutableStateFlow(InboxState())
    val inbox: StateFlow<InboxState> = _inbox.asStateFlow()
    private val _thread = MutableStateFlow<ThreadState?>(null)
    val thread: StateFlow<ThreadState?> = _thread.asStateFlow()
    private var searching: Job? = null
    private var lastTyping = 0L
    private val typingUntil = mutableMapOf<String, Long>()

    init {
        viewModelScope.launch { chats.live.events().collect { route(it) } }
        refreshSummary()
    }

    // ---------------------------------------------------------------- boîte

    fun refreshSummary() = viewModelScope.launch {
        runCatching { repository.summary() }.onSuccess { s -> _inbox.update { it.copy(summary = s) } }
    }

    fun select(folder: ChatFolder) {
        _inbox.update { it.copy(folder = folder) }
        load(folder)
        if (folder == ChatFolder.REQUESTS && _inbox.value.settings == null) loadSettings()
    }

    fun search(query: String) {
        _inbox.update { it.copy(query = query) }
        searching?.cancel()
        searching = viewModelScope.launch {
            if (query.isNotBlank()) delay(250)
            loadNow(_inbox.value.folder)
        }
    }

    fun load(folder: ChatFolder = _inbox.value.folder) = viewModelScope.launch { loadNow(folder) }

    private suspend fun loadNow(folder: ChatFolder) {
        if (_inbox.value.lists[folder] == null) _inbox.update { it.copy(loadStates = it.loadStates + (folder to LoadState.LOADING)) }
        runCatching { repository.conversations(folder, _inbox.value.query) }
            .onSuccess { list ->
                _inbox.update { it.copy(lists = it.lists + (folder to list), loadStates = it.loadStates + (folder to LoadState.LOADED)) }
            }
            .onFailure {
                if (_inbox.value.lists[folder] == null) _inbox.update { s -> s.copy(loadStates = s.loadStates + (folder to LoadState.FAILED)) }
            }
        refreshSummary()
    }

    private suspend fun reloadLists() {
        _inbox.value.lists.keys.forEach { folder ->
            runCatching { repository.conversations(folder, _inbox.value.query) }
                .onSuccess { list -> _inbox.update { it.copy(lists = it.lists + (folder to list)) } }
        }
        refreshSummary()
    }

    /** Épingler en haut de la boîte (trois au plus), ou retirer l'épingle. */
    fun pin(conversation: ChatConversation, pinned: Boolean) = viewModelScope.launch {
        runCatching { repository.pin(conversation.id, pinned) }
            .onSuccess { _inbox.update { it.copy(notice = null) }; reloadLists() }
            .onFailure { show(text(it)) }
    }

    /** Supprimer de ma boîte (de mon côté seulement) ; une demande, la refuser sans que la personne le sache. */
    fun remove(conversation: ChatConversation) = viewModelScope.launch {
        val before = _inbox.value.lists
        _inbox.update { s -> s.copy(lists = s.lists.mapValues { (_, l) -> l.filterNot { it.id == conversation.id } }) }
        runCatching {
            if (conversation.isRequest) repository.refuse(conversation.id) else repository.remove(conversation.id)
        }.onSuccess { refreshSummary() }.onFailure {
            _inbox.update { s -> s.copy(lists = before) }
            show(text(it))
        }
    }

    private fun show(notice: String) {
        _inbox.update { it.copy(notice = notice) }
        viewModelScope.launch {
            delay(5_000)
            if (_inbox.value.notice == notice) _inbox.update { it.copy(notice = null) }
        }
    }

    fun loadSettings() = viewModelScope.launch {
        runCatching { repository.settings() }
            .onSuccess { s -> _inbox.update { it.copy(settings = s, settingsMessage = null) } }
            .onFailure { e -> _inbox.update { it.copy(settingsMessage = text(e)) } }
    }

    fun saveSettings(settings: ChatSettings) = viewModelScope.launch {
        val previous = _inbox.value.settings
        _inbox.update { it.copy(settings = settings) }
        runCatching { repository.saveSettings(settings) }
            .onSuccess { s -> _inbox.update { it.copy(settings = s) } }
            .onFailure { e -> _inbox.update { it.copy(settings = previous, settingsMessage = text(e)) } }
    }

    // ---------------------------------------------------------------- conversation

    fun open(id: String) {
        typingUntil.clear()
        _thread.value = ThreadState(id)
        viewModelScope.launch { loadThread(id) }
    }

    /**
     * Un message écrit (ou en modification) attend d'être envoyé dans la conversation ouverte : la messagerie reste
     * ouverte au retour dans l'app, sur cette conversation.
     */
    val hasUnsentMessage: Boolean
        get() = _thread.value?.let { it.draft.isNotBlank() || it.editing != null } == true

    fun close() {
        _thread.value = null
        viewModelScope.launch { reloadLists() }
    }

    private suspend fun loadThread(id: String) {
        runCatching { repository.conversation(id) to repository.messages(id) }
            .onSuccess { (conversation, messages) ->
                updateThread(id) {
                    it.copy(conversation = conversation, messages = messages, loadState = LoadState.LOADED, hasEarlier = messages.size >= PAGE)
                }
            }
            .onFailure { e -> updateThread(id) { it.copy(loadState = if (it.conversation == null) LoadState.FAILED else it.loadState, notice = text(e)) } }
    }

    fun retry() { _thread.value?.let { t -> viewModelScope.launch { loadThread(t.id) } } }

    /** Les messages d'avant le plus ancien affiché (en remontant la conversation). */
    fun loadEarlier() {
        val thread = _thread.value ?: return
        val first = thread.messages.firstOrNull() ?: return
        if (!thread.hasEarlier || thread.loadingEarlier) return
        updateThread(thread.id) { it.copy(loadingEarlier = true) }
        viewModelScope.launch {
            val earlier = runCatching { repository.messages(thread.id, before = first.id) }.getOrNull()
            updateThread(thread.id) { s ->
                if (earlier == null) return@updateThread s.copy(loadingEarlier = false)
                s.copy(
                    messages = earlier.filter { e -> s.messages.none { it.id == e.id } } + s.messages,
                    hasEarlier = earlier.size >= PAGE,
                    loadingEarlier = false,
                )
            }
        }
    }

    private fun updateThread(id: String, change: (ThreadState) -> ThreadState) {
        _thread.update { current -> if (current?.id == id) change(current) else current }
    }

    fun setDraft(text: String) {
        val thread = _thread.value ?: return
        updateThread(thread.id) { it.copy(draft = text) }
        val now = System.currentTimeMillis()
        if (text.isNotEmpty() && now - lastTyping > 3_000) {
            lastTyping = now
            chats.live.typing(thread.id)
        }
    }

    fun reply(message: ChatMessage) { _thread.value?.let { t -> updateThread(t.id) { it.copy(replyTo = message, editing = null) } } }

    fun startEditing(message: ChatMessage) {
        _thread.value?.let { t -> updateThread(t.id) { it.copy(editing = message, replyTo = null, draft = message.text) } }
    }

    fun cancelBanner() { _thread.value?.let { t -> updateThread(t.id) { it.copy(replyTo = null, editing = null, draft = if (it.editing != null) "" else it.draft) } } }

    fun send(media: List<MediaUpload> = emptyList()) {
        val thread = _thread.value ?: return
        val text = thread.draft.trim()
        val editing = thread.editing
        if (editing != null) {
            if (text.isEmpty()) return
            viewModelScope.launch {
                runCatching { repository.edit(editing.id, text) }
                    .onSuccess { edited -> updateThread(thread.id) { s -> s.copy(messages = s.messages.map { if (it.id == edited.id) edited else it }, editing = null, draft = "", notice = null) } }
                    .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
            }
            return
        }
        if ((text.isEmpty() && media.isEmpty()) || thread.isSending) return
        updateThread(thread.id) { it.copy(isSending = true) }
        viewModelScope.launch {
            runCatching { repository.send(thread.id, text, media, thread.replyTo?.id.orEmpty()) }
                .onSuccess { sent ->
                    updateThread(thread.id) { s ->
                        s.copy(
                            messages = if (s.messages.any { it.id == sent.id }) s.messages else s.messages + sent,
                            draft = if (media.isEmpty()) "" else s.draft, replyTo = null, isSending = false, notice = null,
                        )
                    }
                }
                .onFailure { e -> updateThread(thread.id) { it.copy(isSending = false, notice = text(e)) } }
        }
    }

    fun delete(message: ChatMessage) = viewModelScope.launch {
        runCatching { repository.delete(message.id) }
            .onSuccess {
                removed(message.conversationId, message.id)
                updateThread(message.conversationId) { it.copy(notice = null) }
            }
            .onFailure { e -> updateThread(message.conversationId) { it.copy(notice = text(e)) } }
    }

    fun react(message: ChatMessage, emoji: String?) = viewModelScope.launch {
        runCatching { repository.react(message.id, emoji) }
            .onSuccess { updated -> updateThread(message.conversationId) { s -> s.copy(messages = s.messages.map { if (it.id == updated.id) updated else it }, notice = null) } }
            .onFailure { e -> updateThread(message.conversationId) { it.copy(notice = text(e)) } }
    }

    /** Signaler un message ; vrai si l'équipe l'a reçu. */
    suspend fun report(message: ChatMessage, reason: ReportReason): Boolean =
        runCatching { repository.report(message.id, reason) }.onFailure { e -> updateThread(message.conversationId) { it.copy(notice = text(e)) } }.isSuccess

    fun accept() {
        val thread = _thread.value ?: return
        viewModelScope.launch {
            runCatching { repository.accept(thread.id) }
                .onSuccess { c -> updateThread(thread.id) { it.copy(conversation = c) }; reloadLists() }
                .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
        }
    }

    fun refuse() {
        val thread = _thread.value ?: return
        viewModelScope.launch {
            runCatching { repository.refuse(thread.id) }
                .onSuccess {
                    // La demande quitte la boîte tout de suite, sans attendre que les listes se relisent.
                    _inbox.update { s -> s.copy(lists = s.lists.mapValues { (_, l) -> l.filterNot { it.id == thread.id } }) }
                    close()
                }
                .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
        }
    }

    // ---------------------------------------------------------------- la conversation (détails, « ••• »)

    /** Transférer un message vers d'autres conversations ; vrai si c'est parti. */
    suspend fun forward(message: ChatMessage, conversationIds: List<String>): Boolean =
        runCatching { repository.forward(message.id, conversationIds) }
            .onSuccess { reloadLists() }
            .onFailure { e -> updateThread(message.conversationId) { it.copy(notice = text(e)) } }.isSuccess

    /** Une demande de la conversation ouverte qui change son en-tête (sourdine, thème…) : le serveur renvoie la conversation. */
    private fun change(action: suspend (String) -> ChatConversation) {
        val thread = _thread.value ?: return
        viewModelScope.launch {
            runCatching { action(thread.id) }
                .onSuccess { c ->
                    updateThread(thread.id) { it.copy(conversation = c, notice = null) }
                    refreshMessages(thread.id)
                    reloadLists()
                }
                .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
        }
    }

    fun mute(muted: Boolean) = change { repository.mute(it, muted) }
    fun setTheme(theme: String) = change { repository.setTheme(it, theme) }
    fun setEphemeral(seconds: Int) = change { repository.setEphemeral(it, seconds) }
    fun setTitle(title: String) = change { repository.setTitle(it, title) }
    fun setNickname(handle: String, nickname: String) = change { repository.setNickname(it, handle, nickname) }
    fun addMembers(handles: List<String>) = change { repository.addMembers(it, handles) }

    // ---------------------------------------------------------------- groupes animés

    /** Qui écrit dans le groupe que j'anime. */
    fun setWriteMode(mode: ChatWriteMode) = change { repository.setWriteMode(it, mode) }

    /** Donner la parole à un membre, ou la lui retirer. */
    fun setWriter(handle: String, canWrite: Boolean) = change { repository.setWriter(it, handle, canWrite) }

    /** « Demander à écrire » : ma phrase part au créateur du groupe. */
    fun askToWrite(sentence: String) = change { repository.askToWrite(it, sentence) }

    /** Les demandes pour écrire, quand j'anime le groupe et que je choisis qui écrit ; sinon aucune. */
    fun loadWriteRequests() {
        val thread = _thread.value ?: return
        val conversation = thread.conversation
        if (conversation?.isOwner != true || conversation.writeMode != ChatWriteMode.CHOSEN) {
            updateThread(thread.id) { it.copy(writeRequests = emptyList()) }
            return
        }
        viewModelScope.launch {
            runCatching { repository.writeRequests(thread.id) }.onSuccess { fresh -> updateThread(thread.id) { it.copy(writeRequests = fresh) } }
        }
    }

    /** Donner la parole à qui la demande, ou non. */
    fun answer(request: ChatWriteRequest, accept: Boolean) {
        val thread = _thread.value ?: return
        viewModelScope.launch {
            runCatching { repository.answerWriteRequest(thread.id, request.person.handle, accept) }
                .onSuccess { left ->
                    updateThread(thread.id) { it.copy(writeRequests = left, notice = null) }
                    runCatching { repository.conversation(thread.id) }.onSuccess { c -> updateThread(thread.id) { it.copy(conversation = c) } }
                    reloadLists()
                }
                .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
        }
    }

    /** Mon aura sur un message du groupe, de −5 à +5 ; null la reprend. */
    fun giveAura(message: ChatMessage, points: Int?) = viewModelScope.launch {
        runCatching { repository.giveAura(message.id, points) }
            .onSuccess { updated -> updateThread(message.conversationId) { s -> s.copy(messages = s.messages.map { if (it.id == updated.id) updated else it }, notice = null) } }
            .onFailure { e -> updateThread(message.conversationId) { it.copy(notice = text(e)) } }
    }

    /** Créer un groupe : il s'ouvre ; `null` si c'est fait, sinon ce qui l'a empêché. */
    suspend fun createGroup(draft: ChatGroupDraft): String? = runCatching { repository.createGroup(draft) }.fold(
        onSuccess = { group ->
            open(group.id)
            viewModelScope.launch { reloadLists() }
            null
        },
        onFailure = { text(it) },
    )

    /** Écrire à une ou plusieurs personnes depuis « Nouveau » : la conversation s'ouvre ; `null` si c'est fait. */
    suspend fun startWith(handles: List<String>, title: String): String? = runCatching { repository.open(handles, title) }.fold(
        onSuccess = { conversation ->
            open(conversation.id)
            null
        },
        onFailure = { text(it) },
    )

    /** Restreindre l'autre personne (ou non) : ses messages arrivent dans mes demandes, sans qu'elle le sache. */
    fun restrict(handle: String, restricted: Boolean) {
        val thread = _thread.value ?: return
        viewModelScope.launch {
            runCatching { repository.restrict(handle, restricted) }
                .onSuccess {
                    runCatching { repository.conversation(thread.id) }.onSuccess { c -> updateThread(thread.id) { it.copy(conversation = c, notice = null) } }
                    reloadLists()
                }
                .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
        }
    }

    /** Quitter la conversation ouverte : de mon côté (supprimer), en bloquant l'autre, ou en quittant le groupe. */
    private fun leaveThread(action: suspend (String) -> Unit) {
        val thread = _thread.value ?: return
        viewModelScope.launch {
            runCatching { action(thread.id) }
                .onSuccess {
                    _inbox.update { s -> s.copy(lists = s.lists.mapValues { (_, l) -> l.filterNot { it.id == thread.id } }) }
                    close()
                }
                .onFailure { e -> updateThread(thread.id) { it.copy(notice = text(e)) } }
        }
    }

    fun removeForMe() = leaveThread { repository.remove(it) }
    fun removeAndBlock() = leaveThread { repository.removeAndBlock(it) }
    fun leave() = leaveThread { repository.leave(it) }

    suspend fun searchIn(words: String): List<ChatMessage> {
        val thread = _thread.value ?: return emptyList()
        return runCatching { repository.search(thread.id, words) }.getOrDefault(emptyList())
    }

    suspend fun shared(what: ChatShared): List<ChatMessage> {
        val thread = _thread.value ?: return emptyList()
        return runCatching { repository.shared(thread.id, what) }.getOrDefault(emptyList())
    }

    /** Bloquer une personne depuis une conversation ; `null` si c'est fait, sinon le message à afficher. */
    suspend fun block(handle: String): String? = runCatching { blockCreator(handle) }.fold(
        onSuccess = {
            _thread.value?.let { t ->
                runCatching { repository.conversation(t.id) }.onSuccess { c -> updateThread(t.id) { it.copy(conversation = c) } }
            }
            null
        },
        onFailure = { text(it) },
    )

    /** Signaler un compte depuis une conversation (l'équipe le reçoit, la personne n'en sait rien) ; `null` si c'est parti. */
    suspend fun reportAccount(handle: String, reason: ReportReason): String? =
        runCatching { sendReport(ReportKind.ACCOUNT, handle, reason, "") }.fold(onSuccess = { null }, onFailure = { text(it) })

    /** Écrire à plusieurs : un groupe (nommé ou non) s'ouvre. */
    fun startGroup(handles: List<String>, title: String) = viewModelScope.launch {
        runCatching { repository.open(handles, title) }
            .onSuccess { open(it.id) }
            .onFailure { show(text(it)) }
    }

    /** Les conversations où transférer un message : celles de la boîte, demandes exclues. */
    suspend fun forwardTargets(): List<ChatConversation> =
        runCatching { repository.conversations(ChatFolder.ALL) }.getOrDefault(emptyList()).filter { !it.isRequest && it.canWrite }

    /**
     * Partager une œuvre (« Envoyer à… ») : elle part en message, avec sa carte et le mot [text] s'il y en a un, dans
     * la conversation donnée ou dans celle à deux avec [handle] (ouverte si besoin). `null` si c'est parti, sinon ce
     * qui a empêché l'envoi.
     */
    suspend fun sendWork(workId: String, conversationId: String? = null, handle: String? = null, text: String = ""): String? = runCatching {
        val id = conversationId ?: repository.open(listOfNotNull(handle)).id
        repository.send(id, text, contentId = workId)
    }.fold(
        onSuccess = { reloadLists(); null },
        onFailure = { if (it is DinizFailure.Rejected) it.reason else tr("Le message n'a pas pu partir. Réessaie dans un instant.") },
    )

    /** Un message effacé : il quitte la conversation, et les réponses qui le citaient sont reprises du serveur. */
    private fun removed(conversationId: String, messageId: String) {
        val thread = _thread.value?.takeIf { it.id == conversationId } ?: return
        val quoting = thread.messages.any { it.replyTo?.id == messageId }
        updateThread(conversationId) { s ->
            s.copy(
                messages = s.messages.filterNot { it.id == messageId },
                replyTo = s.replyTo?.takeIf { it.id != messageId },
                editing = s.editing?.takeIf { it.id != messageId },
            )
        }
        if (quoting) viewModelScope.launch { refreshMessages(conversationId) }
    }

    private suspend fun refreshMessages(conversationId: String) {
        runCatching { repository.messages(conversationId) }.onSuccess { latest ->
            updateThread(conversationId) { s ->
                val byId = latest.associateBy { it.id }
                val kept = s.messages.map { byId[it.id] ?: it }
                s.copy(messages = kept + latest.filter { l -> kept.none { it.id == l.id } })
            }
        }
    }

    // ---------------------------------------------------------------- temps réel

    private suspend fun route(event: ChatEvent) {
        val open = _thread.value?.id == event.conversationId
        when (event) {
            is ChatEvent.Typing -> if (open) typing(event.conversationId, event.handle)
            is ChatEvent.MessageDeleted -> if (open) removed(event.conversationId, event.messageId)
            is ChatEvent.Message, is ChatEvent.MessageUpdated -> if (open) {
                updateThread(event.conversationId) { it.copy(typing = emptyList()) }
                refreshMessages(event.conversationId)
                runCatching { repository.conversation(event.conversationId) }.onSuccess { c -> updateThread(event.conversationId) { it.copy(conversation = c) } }
            }
            is ChatEvent.Read, is ChatEvent.Conversation -> if (open) {
                runCatching { repository.conversation(event.conversationId) }.onSuccess { c -> updateThread(event.conversationId) { it.copy(conversation = c) } }
            }
            is ChatEvent.ConversationDeleted -> {
                _inbox.update { s -> s.copy(lists = s.lists.mapValues { (_, l) -> l.filterNot { it.id == event.conversationId } }) }
                if (open) _thread.value = null
            }
        }
        if (event !is ChatEvent.Typing) reloadLists()
    }

    private fun typing(conversationId: String, handle: String) {
        typingUntil[handle] = System.currentTimeMillis() + 5_000
        publishTyping(conversationId)
        viewModelScope.launch {
            delay(5_200)
            publishTyping(conversationId)
        }
    }

    private fun publishTyping(conversationId: String) {
        val now = System.currentTimeMillis()
        val members = _thread.value?.conversation?.members.orEmpty()
        val names = typingUntil.filterValues { it > now }.keys.mapNotNull { handle ->
            members.firstOrNull { it.person.handle == handle }?.let { it.nickname.ifEmpty { it.person.displayName } }
        }
        updateThread(conversationId) { it.copy(typing = names) }
    }

    private companion object {
        /** Une page de messages, comme le serveur. */
        const val PAGE = 50
    }

    private fun text(error: Throwable): String = when (error) {
        is DinizFailure.NotSignedIn -> tr("Crée ton compte dans Profil pour écrire.")
        is DinizFailure.Rejected -> error.reason
        else -> tr("Le serveur est injoignable. Réessaie dans un instant.")
    }
}
