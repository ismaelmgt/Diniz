import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, Query, Request, WebSocket, WebSocketDisconnect, status

from app.core.deps import SessionDep, SettingsDep
from app.core.errors import UnauthorizedError, error_responses
from app.core.live import LiveHub
from app.modules.identity.api import MESSAGES, NEW_CONVERSATIONS, REACTIONS, REPORTS, CurrentAccount, per_account
from app.modules.messages.schemas import (
    ChatAuraIn,
    ChatConversationOut,
    ChatCreateIn,
    ChatEditIn,
    ChatEphemeralIn,
    ChatFolder,
    ChatForwardIn,
    ChatGroupProfileIn,
    ChatInviteOut,
    ChatMembersIn,
    ChatMessageIn,
    ChatMessageOut,
    ChatMuteIn,
    ChatNicknameIn,
    ChatPinIn,
    ChatReactionIn,
    ChatReportIn,
    ChatSettingsIn,
    ChatSettingsOut,
    ChatSummaryOut,
    ChatThemeIn,
    ChatTitleIn,
    ChatWriteModeIn,
    ChatWriteRequestIn,
    ChatWriteRequestOut,
    ChatWriterIn,
)
from app.modules.messages.service import MessageService
from app.modules.reports.schemas import ReportOut
from app.modules.voice.service import VoiceService

router = APIRouter(prefix="/v1/messages", tags=["messagerie"])
me_router = APIRouter(prefix="/v1/me/messages", tags=["messagerie"])
live_router = APIRouter(tags=["messagerie"])


def _service(session: SessionDep, settings: SettingsDep, request: Request) -> MessageService:
    state = request.app.state
    return MessageService.for_session(session, settings, state.live, state.push, state.attempts)


Service = Annotated[MessageService, Depends(_service)]


# Réglages


@me_router.get(
    "/settings",
    operation_id="chatSettings",
    summary="Qui peut m'écrire, accusés de lecture",
    responses=error_responses(401),
)
async def settings(account: CurrentAccount, service: Service) -> ChatSettingsOut:
    return await service.settings(account)


@me_router.put(
    "/settings",
    operation_id="setChatSettings",
    summary="Changer mes réglages de messagerie",
    responses=error_responses(401),
)
async def set_settings(data: ChatSettingsIn, account: CurrentAccount, service: Service) -> ChatSettingsOut:
    return await service.update_settings(account, data)


@me_router.put(
    "/restricted/{handle}",
    operation_id="restrictInChat",
    summary="Restreindre un compte : ses messages arrivent dans Demandes, il ne voit pas quand je les lis",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def restrict(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.restrict(account, handle, True)


@me_router.delete(
    "/restricted/{handle}",
    operation_id="unrestrictInChat",
    summary="Ne plus restreindre ce compte",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def unrestrict(handle: str, account: CurrentAccount, service: Service) -> None:
    await service.restrict(account, handle, False)


# Boîte de réception


@router.get(
    "/summary",
    operation_id="chatSummary",
    summary="Non lus et demandes, pour l'entrée de la messagerie",
    responses=error_responses(401),
)
async def summary(account: CurrentAccount, service: Service) -> ChatSummaryOut:
    return await service.summary(account)


@router.get(
    "/conversations",
    operation_id="listConversations",
    summary="Mes conversations, la plus récente d'abord : toutes, les projets, ou les demandes",
    responses=error_responses(401),
)
async def conversations(
    account: CurrentAccount,
    service: Service,
    folder: ChatFolder = ChatFolder.ALL,
    q: Annotated[str, Query(max_length=60, description="Chercher une conversation par nom")] = "",
) -> list[ChatConversationOut]:
    return await service.conversations(account, folder, q)


@router.post(
    "/conversations",
    operation_id="openConversation",
    summary="Écrire à quelqu'un (la conversation existante, sinon une nouvelle) ou créer un groupe",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("conversation", NEW_CONVERSATIONS)],
)
async def open_conversation(data: ChatCreateIn, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.open(account, data)


@router.get(
    "/conversations/{conversation_id}",
    operation_id="getConversation",
    summary="Une conversation : ses membres, ses réglages, le « Vu »",
    responses=error_responses(401, 404),
)
async def conversation(conversation_id: str, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.conversation(account, conversation_id)


@router.get(
    "/projects/{project_id}",
    operation_id="getProjectConversation",
    summary="La conversation d'équipe d'un projet (créée au besoin, l'équipe à jour)",
    responses=error_responses(401, 404),
)
async def project_conversation(project_id: uuid.UUID, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.project_conversation(account, project_id)


@router.get(
    "/conversations/{conversation_id}/messages",
    operation_id="listChatMessages",
    summary="Ses messages, du plus ancien au plus récent : les derniers, ceux d'avant `before` ou d'après `after`",
    responses=error_responses(401, 404),
)
async def messages(
    conversation_id: str,
    account: CurrentAccount,
    service: Service,
    before: Annotated[str, Query(max_length=36)] = "",
    after: Annotated[str, Query(max_length=36)] = "",
) -> list[ChatMessageOut]:
    return await service.messages(account, conversation_id, before, after)


@router.post(
    "/conversations/{conversation_id}/messages",
    operation_id="sendChatMessage",
    summary="Envoyer un message : du texte, des photos ou vidéos, un message vocal, une œuvre ; en réponse à un autre",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("message", MESSAGES)],
)
async def send(conversation_id: str, data: ChatMessageIn, account: CurrentAccount, service: Service) -> ChatMessageOut:
    return await service.send(account, conversation_id, data)


@router.get(
    "/conversations/{conversation_id}/search",
    operation_id="searchChat",
    summary="Chercher dans les messages de la conversation",
    responses=error_responses(401, 404),
)
async def search(
    conversation_id: str, account: CurrentAccount, service: Service, q: Annotated[str, Query(max_length=60)] = ""
) -> list[ChatMessageOut]:
    return await service.search(account, conversation_id, q)


@router.get(
    "/conversations/{conversation_id}/shared",
    operation_id="chatShared",
    summary="Partagés dans la conversation : works (œuvres), media (photos et vidéos) ou links (liens)",
    responses=error_responses(401, 404),
)
async def shared(
    conversation_id: str,
    account: CurrentAccount,
    service: Service,
    what: Annotated[str, Query(pattern="^(works|media|links)$")] = "media",
) -> list[ChatMessageOut]:
    return await service.shared(account, conversation_id, what)


@router.post(
    "/conversations/{conversation_id}/accept",
    operation_id="acceptChatRequest",
    summary="Accepter une demande : la conversation s'ouvre, et l'autre voit désormais que j'ai lu",
    responses=error_responses(401, 404),
)
async def accept(conversation_id: str, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.accept(account, conversation_id)


@router.post(
    "/conversations/{conversation_id}/refuse",
    operation_id="refuseChatRequest",
    summary="Refuser une demande : elle disparaît de mon côté, l'autre n'en sait rien",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def refuse(conversation_id: str, account: CurrentAccount, service: Service) -> None:
    await service.refuse(account, conversation_id)


@router.delete(
    "/conversations/{conversation_id}",
    operation_id="removeConversation",
    summary="Supprimer la conversation de mon côté : l'autre garde la sienne",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 404),
)
async def remove(conversation_id: str, account: CurrentAccount, service: Service) -> None:
    await service.remove_for_me(account, conversation_id)


@router.post(
    "/conversations/{conversation_id}/remove-and-block",
    operation_id="removeConversationAndBlock",
    summary="Supprimer et bloquer : la conversation disparaît des deux côtés, définitivement",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def remove_and_block(conversation_id: str, account: CurrentAccount, service: Service) -> None:
    await service.remove_and_block(account, conversation_id)


@router.put(
    "/conversations/{conversation_id}/mute",
    operation_id="muteConversation",
    summary="Sourdine",
    responses=error_responses(401, 404),
)
async def mute(
    conversation_id: str, data: ChatMuteIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.mute(account, conversation_id, data.muted)


@router.put(
    "/conversations/{conversation_id}/pin",
    operation_id="pinConversation",
    summary="Épingler en haut de ma boîte (trois au plus), ou retirer l'épingle",
    responses=error_responses(401, 403, 404),
)
async def pin(conversation_id: str, data: ChatPinIn, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.pin(account, conversation_id, data.pinned)


@router.put(
    "/conversations/{conversation_id}/theme",
    operation_id="setConversationTheme",
    summary="Thème de la conversation",
    responses=error_responses(401, 403, 404),
)
async def theme(
    conversation_id: str, data: ChatThemeIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_theme(account, conversation_id, data.theme)


@router.put(
    "/conversations/{conversation_id}/ephemeral",
    operation_id="setConversationEphemeral",
    summary="Messages éphémères : désactivés, 24 h ou 7 jours",
    responses=error_responses(401, 403, 404),
)
async def ephemeral(
    conversation_id: str, data: ChatEphemeralIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_ephemeral(account, conversation_id, data.seconds)


@router.put(
    "/conversations/{conversation_id}/title",
    operation_id="setConversationTitle",
    summary="Nom du groupe",
    responses=error_responses(401, 403, 404),
)
async def title(
    conversation_id: str, data: ChatTitleIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_title(account, conversation_id, data.title)


@router.put(
    "/conversations/{conversation_id}/nicknames/{handle}",
    operation_id="setChatNickname",
    summary="Surnom d'une personne dans la conversation",
    responses=error_responses(401, 403, 404),
)
async def nickname(
    conversation_id: str, handle: str, data: ChatNicknameIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_nickname(account, conversation_id, handle, data.nickname)


@router.post(
    "/conversations/{conversation_id}/members",
    operation_id="addChatMembers",
    summary="Ajouter des personnes au groupe",
    responses=error_responses(401, 403, 404, 429),
)
async def add_members(
    conversation_id: str, data: ChatMembersIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.add_members(account, conversation_id, data.handles)


@router.delete(
    "/conversations/{conversation_id}/members/me",
    operation_id="leaveChat",
    summary="Quitter le groupe",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def leave(conversation_id: str, account: CurrentAccount, service: Service) -> None:
    await service.leave(account, conversation_id)


# Un groupe animé : son créateur décide qui écrit


@router.put(
    "/conversations/{conversation_id}/profile",
    operation_id="setChatGroupProfile",
    summary="Description et photo du groupe",
    responses=error_responses(401, 403, 404),
)
async def group_profile(
    conversation_id: str, data: ChatGroupProfileIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_group_profile(account, conversation_id, data.description, data.photo_id)


@router.put(
    "/conversations/{conversation_id}/write-mode",
    operation_id="setChatWriteMode",
    summary="Qui écrit dans le groupe : tout le monde, ceux que je choisis, ou moi seul (son créateur)",
    responses=error_responses(401, 403, 404),
)
async def write_mode(
    conversation_id: str, data: ChatWriteModeIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_write_mode(account, conversation_id, data.write_mode)


@router.put(
    "/conversations/{conversation_id}/writers/{handle}",
    operation_id="setChatWriter",
    summary="Donner la parole à un membre, ou la lui retirer (son créateur)",
    responses=error_responses(401, 403, 404),
)
async def writer(
    conversation_id: str, handle: str, data: ChatWriterIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.set_writer(account, conversation_id, handle, data.can_write)


@router.post(
    "/conversations/{conversation_id}/write-requests",
    operation_id="requestToWriteInChat",
    summary="Demander à écrire, en une phrase que seul le créateur lit",
    responses=error_responses(401, 403, 404),
)
async def request_write(
    conversation_id: str, data: ChatWriteRequestIn, account: CurrentAccount, service: Service
) -> ChatConversationOut:
    return await service.request_write(account, conversation_id, data.sentence)


@router.get(
    "/conversations/{conversation_id}/write-requests",
    operation_id="listChatWriteRequests",
    summary="Les demandes pour écrire en attente (son créateur)",
    responses=error_responses(401, 403, 404),
)
async def write_requests(conversation_id: str, account: CurrentAccount, service: Service) -> list[ChatWriteRequestOut]:
    return await service.write_requests(account, conversation_id)


@router.post(
    "/conversations/{conversation_id}/write-requests/{handle}/accept",
    operation_id="acceptChatWriteRequest",
    summary="Donner la parole à qui l'a demandée",
    responses=error_responses(401, 403, 404),
)
async def accept_write_request(
    conversation_id: str, handle: str, account: CurrentAccount, service: Service
) -> list[ChatWriteRequestOut]:
    return await service.answer_write_request(account, conversation_id, handle, True)


@router.post(
    "/conversations/{conversation_id}/write-requests/{handle}/refuse",
    operation_id="refuseChatWriteRequest",
    summary="Refuser une demande pour écrire (elle peut revenir une semaine plus tard)",
    responses=error_responses(401, 403, 404),
)
async def refuse_write_request(
    conversation_id: str, handle: str, account: CurrentAccount, service: Service
) -> list[ChatWriteRequestOut]:
    return await service.answer_write_request(account, conversation_id, handle, False)


@router.put(
    "/conversations/{conversation_id}/invite",
    operation_id="createChatInvite",
    summary="Un nouveau lien d'invitation au groupe (l'ancien ne marche plus)",
    responses=error_responses(401, 403, 404),
)
async def create_invite(conversation_id: str, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.set_invite(account, conversation_id, True)


@router.delete(
    "/conversations/{conversation_id}/invite",
    operation_id="deleteChatInvite",
    summary="Plus de lien d'invitation au groupe",
    responses=error_responses(401, 403, 404),
)
async def delete_invite(conversation_id: str, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.set_invite(account, conversation_id, False)


@router.get(
    "/invites/{code}",
    operation_id="getChatInvite",
    summary="Un groupe vu depuis son lien d'invitation, avant de le rejoindre",
    responses=error_responses(401, 404),
)
async def invite(code: str, account: CurrentAccount, service: Service) -> ChatInviteOut:
    return await service.invite(account, code)


@router.post(
    "/invites/{code}/join",
    operation_id="joinChatByInvite",
    summary="Rejoindre un groupe par son lien d'invitation",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("conversation", NEW_CONVERSATIONS)],
)
async def join(code: str, account: CurrentAccount, service: Service) -> ChatConversationOut:
    return await service.join(account, code)


# Un message


@router.patch(
    "/{message_id}",
    operation_id="editChatMessage",
    summary="Modifier mon message (dans les 15 minutes)",
    responses=error_responses(401, 403, 404),
)
async def edit(message_id: str, data: ChatEditIn, account: CurrentAccount, service: Service) -> ChatMessageOut:
    return await service.edit(account, message_id, data.text)


@router.delete(
    "/{message_id}",
    operation_id="deleteChatMessage",
    summary="Supprimer mon message pour tout le monde, sans trace (72 h ; à tout moment dans une demande)",
    status_code=status.HTTP_204_NO_CONTENT,
    responses=error_responses(401, 403, 404),
)
async def delete(message_id: str, account: CurrentAccount, service: Service) -> None:
    await service.delete(account, message_id)


@router.put(
    "/{message_id}/reaction",
    operation_id="reactToChatMessage",
    summary="Ma réaction (un émoji, visible des seuls membres)",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("reaction", REACTIONS)],
)
async def react(message_id: str, data: ChatReactionIn, account: CurrentAccount, service: Service) -> ChatMessageOut:
    return await service.react(account, message_id, data.emoji)


@router.delete(
    "/{message_id}/reaction",
    operation_id="unreactToChatMessage",
    summary="Retirer ma réaction",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("reaction", REACTIONS)],
)
async def unreact(message_id: str, account: CurrentAccount, service: Service) -> ChatMessageOut:
    return await service.react(account, message_id, None)


@router.put(
    "/{message_id}/aura",
    operation_id="giveAuraToChatMessage",
    summary="Mon aura sur un message d'un groupe (de −5 à +5), qui reste dans le groupe",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("reaction", REACTIONS)],
)
async def message_aura(message_id: str, data: ChatAuraIn, account: CurrentAccount, service: Service) -> ChatMessageOut:
    return await service.give_aura(account, message_id, data.points)


@router.delete(
    "/{message_id}/aura",
    operation_id="removeAuraFromChatMessage",
    summary="Retirer mon aura d'un message",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("reaction", REACTIONS)],
)
async def remove_message_aura(message_id: str, account: CurrentAccount, service: Service) -> ChatMessageOut:
    return await service.give_aura(account, message_id, None)


@router.post(
    "/{message_id}/forward",
    operation_id="forwardChatMessage",
    summary="Transférer un message dans d'autres conversations",
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("message", MESSAGES)],
)
async def forward(
    message_id: str, data: ChatForwardIn, account: CurrentAccount, service: Service
) -> list[ChatMessageOut]:
    return await service.forward(account, message_id, data.conversation_ids)


@router.post(
    "/{message_id}/report",
    operation_id="reportChatMessage",
    summary="Signaler un message à l'équipe : son auteur n'en sait rien",
    status_code=status.HTTP_201_CREATED,
    responses=error_responses(401, 403, 404, 429),
    dependencies=[per_account("report", REPORTS)],
)
async def report(message_id: str, data: ChatReportIn, account: CurrentAccount, service: Service) -> ReportOut:
    return await service.report(account, message_id, data)


# Temps réel


@live_router.websocket("/v1/live")
async def live(socket: WebSocket) -> None:
    """La connexion temps réel de l'app, ouverte avec l'en-tête `Authorization: Bearer …`.

    Le serveur envoie {"type": …, "conversation_id": …} : `message` (et `message_id`), `message_updated`,
    `message_deleted`, `read`, `typing` (et `handle`), `conversation`, `conversation_deleted`. L'app envoie
    {"type": "typing", "conversation_id": …} pendant qu'on écrit, et {"type": "ping"} pour garder la connexion.
    Les appels audio y passent aussi (module voice) : `call_incoming`, `call_accepted`, `call_ended`, `call_signal`.
    """
    hub: LiveHub = socket.app.state.live
    settings = socket.app.state.settings
    scheme, _, token = socket.headers.get("authorization", "").partition(" ")
    account = None
    if scheme.lower() == "bearer" and token:
        async for session in socket.app.state.database.session():
            try:
                account = await MessageService.for_session(session, settings, hub).authenticate(token)
            except UnauthorizedError:
                account = None
    if account is None:
        await socket.close(code=4401)
        return
    await socket.accept()
    hub.add(account.id, socket)
    try:
        # Un appel qui sonne encore pour ce compte : l'app arrive pendant la sonnerie (sans push, sur Android).
        async for session in socket.app.state.database.session():
            voice = VoiceService.for_session(session, settings, hub, socket.app.state.push)
            for ringing in await voice.ringing_events(account.id):
                await socket.send_json(ringing)
        while True:
            try:
                event = await socket.receive_json()
            except ValueError:
                continue
            if not isinstance(event, dict):
                continue
            if event.get("type") == "ping":
                await socket.send_json({"type": "pong"})
            elif event.get("type") == "typing":
                async for session in socket.app.state.database.session():
                    service = MessageService.for_session(session, settings, hub)
                    await service.typing(account, str(event.get("conversation_id", "")))
    except WebSocketDisconnect:
        pass
    finally:
        hub.remove(account.id, socket)
