"""Les mails de Diniz, tous sur la même carte (direction A, « claire », choisie le 28 nov. 2026) : une carte blanche, le
lion Aube et « Diniz », un titre, une phrase, puis selon le mail un code en six cases violettes, un encadré (l'appareil,
le motif d'une décision) ou une liste ; une note en bas. En tableaux et styles en ligne : la seule mise en page que
Gmail, Apple Mail et Outlook respectent tous. Le lion est joint au message (`cid:lion`) : il s'affiche sans dépendre
d'une adresse publique. Chaque mail a sa version texte, pour les messageries sans HTML.

Ils sont rares exprès : la sécurité du compte, les décisions de modération (DSA), les obligations légales ; la
bienvenue et le résumé de la semaine seulement pour qui les a acceptés."""

from datetime import datetime
from html import escape
from pathlib import Path

from app.core.i18n import current_language, tr
from app.core.mail import MailContent

LION = (Path(__file__).parent / "assets" / "lion-mail.png").read_bytes()
_RIGHT_TO_LEFT = frozenset({"ar", "he", "fa", "ur"})
_FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Inter,Roboto,Helvetica,Arial,sans-serif"


def _tagline() -> str:
    return tr("Diniz · le réseau des artistes")


def _not_you() -> str:
    return tr(
        "Si ce n'est pas toi : ouvre Diniz, change ton mot de passe dans Paramètres, puis Sécurité, et déconnecte les "
        "appareils que tu ne reconnais pas."
    )


# ─── Sécurité ───


def code_email(purpose: str, code: str) -> MailContent:
    title = {
        "signup": tr("Ton code pour vérifier ton adresse"),
        "add": tr("Ton code pour ajouter cette adresse"),
        "reset": tr("Ton code pour changer de mot de passe"),
    }[purpose]
    return _card(
        subject=tr("Ton code Diniz : {code}", code=code),
        title=title,
        lead=tr("Tape-le dans l'app. Il est valable 15 minutes."),
        code=code,
        note=tr("Tu n'as rien demandé ? Ignore ce message : personne n'a accès à ton compte."),
    )


def already_registered_email(handle: str) -> MailContent:
    """Avec l'identifiant du compte : qui l'a oublié n'a pas d'autre moyen de le retrouver."""
    return _card(
        subject=tr("Tu as déjà un compte Diniz"),
        title=tr("Cette adresse a déjà un compte"),
        lead=tr(
            "Quelqu'un, sans doute toi, a voulu créer un compte avec cette adresse. Elle sert déjà à un compte Diniz : "
            "connecte-toi, ou choisis Mot de passe oublié si tu ne t'en souviens plus."
        ),
        box=[tr("Ton identifiant : @{handle}", handle=handle)],
        note=tr("Tu n'as rien demandé ? Ignore ce message : personne n'a accès à ton compte."),
    )


def new_login_email(device: str, at: datetime, *, recovered: bool) -> MailContent:
    when = at.strftime("%d/%m/%Y · %H:%M UTC")
    if recovered:
        return _card(
            subject=tr("Ton compte Diniz a été récupéré"),
            title=tr("Ton compte a été récupéré"),
            lead=tr("Un nouveau mot de passe a été choisi, et tes autres appareils ont été déconnectés."),
            box=[device or tr("Appareil inconnu"), when],
            note=_not_you(),
        )
    return _card(
        subject=tr("Nouvelle connexion à ton compte Diniz"),
        title=tr("Nouvelle connexion à ton compte"),
        lead=tr("Ton compte vient de s'ouvrir sur cet appareil :"),
        box=[device or tr("Appareil inconnu"), when],
        note=_not_you(),
    )


def password_changed_email() -> MailContent:
    return _card(
        subject=tr("Ton mot de passe Diniz a changé"),
        title=tr("Ton mot de passe a changé"),
        lead=tr("Tes autres appareils ont été déconnectés. Celui où tu l'as changé reste connecté."),
        note=_not_you(),
    )


def email_changed_email(new_address: str) -> MailContent:
    return _card(
        subject=tr("L'adresse de ton compte Diniz a changé"),
        title=tr("L'adresse de ton compte a changé"),
        lead=tr("Les mails de Diniz partiront désormais à cette adresse :"),
        box=[_masked(new_address)],
        note=tr(
            "Si ce n'est pas toi, quelqu'un a peut-être accès à ton compte : ouvre Diniz, change ton mot de passe et "
            "remets ton adresse dans Paramètres, puis Sécurité."
        ),
    )


def deletion_requested_email(deadline: datetime) -> MailContent:
    return _card(
        subject=tr("La suppression de ton compte Diniz est demandée"),
        title=tr("Ton compte sera supprimé"),
        lead=tr(
            "Tu as jusqu'au {date} pour changer d'avis : reconnecte-toi, et rien ne sera effacé.", date=_date(deadline)
        ),
        note=tr("Après cette date, ton compte, tes œuvres et tes messages seront effacés pour de bon."),
    )


def welcome_email(name: str) -> MailContent:
    return _card(
        subject=tr("Bienvenue sur Diniz"),
        title=tr("Bienvenue, {name}", name=name),
        lead=tr("Ton compte est prêt. Publie une première œuvre, suis des artistes, et entre dans une battle."),
        items=[
            tr("L'aura se donne aux œuvres, pas aux likes."),
            tr("Ce que tu publies reste à toi : daté, crédité, protégé."),
            tr("Tes réglages de mails sont dans Paramètres, puis Notifications."),
        ],
        note=_tagline(),
    )


# ─── Modération (DSA) ───


def moderation_email(label: str) -> MailContent:
    return _card(
        subject=tr("Une décision de modération te concerne"),
        title=tr("Une décision de modération te concerne"),
        lead=tr("Voici la décision et son motif :"),
        box=[label],
        note=tr(
            "Tu peux contester cette décision depuis Diniz, dans Activité : une autre personne réexaminera ton cas."
        ),
    )


def report_outcome_email(label: str) -> MailContent:
    return _card(
        subject=tr("Ton signalement a été examiné"),
        title=tr("Ton signalement a été examiné"),
        lead=tr("Merci de nous avoir aidés. Voici la suite donnée :"),
        box=[label],
        note=tr("Le nom de la personne signalée et celui de qui a décidé ne sont jamais communiqués."),
    )


def appeal_outcome_email(label: str) -> MailContent:
    return _card(
        subject=tr("Ton recours a été tranché"),
        title=tr("Ton recours a été tranché"),
        lead=tr("Une autre personne a réexaminé la décision. Voici son issue :"),
        box=[label],
        note=tr(
            "Si tu n'es toujours pas d'accord, tu peux saisir un organisme de règlement extrajudiciaire (DSA, art. 21)."
        ),
    )


# ─── Obligations légales ───


def terms_changed_email(effective: datetime, summary: list[str]) -> MailContent:
    return _card(
        subject=tr("Nos conditions d'utilisation changent"),
        title=tr("Nos conditions d'utilisation changent"),
        lead=tr("Elles entrent en vigueur le {date}. Ce qui change :", date=_date(effective)),
        items=summary,
        note=tr(
            "Tu peux les relire dans Diniz, Paramètres, puis Mentions légales. Si tu ne les acceptes pas, tu peux "
            "supprimer ton "
            "compte avant cette date."
        ),
    )


# ─── Résumé de la semaine (accepté par la personne) ───


def weekly_email(aura: float, aura_title: str, works: list[tuple[str, str]]) -> MailContent:
    items: list[str] = []
    if aura > 0:
        points = f"{aura:g}"
        items.append(
            tr("+{points} d'aura sur « {title} »", points=points, title=aura_title)
            if aura_title
            else tr("+{points} d'aura sur tes œuvres", points=points)
        )
    items += [
        tr("{name} a publié « {title} »", name=name, title=title or tr("Sans titre")) for name, title in works[:6]
    ]
    return _card(
        subject=tr("Ta semaine sur Diniz"),
        title=tr("Ta semaine sur Diniz"),
        lead=tr("Ce qui s'est passé pendant que tu créais :"),
        items=items,
        note=tr(
            "Tu reçois ce résumé parce que tu l'as demandé. Tu peux l'arrêter dans Paramètres, puis Notifications."
        ),
    )


# ─── La carte ───


def _card(
    *,
    subject: str,
    title: str,
    lead: str,
    note: str,
    code: str = "",
    box: list[str] | None = None,
    items: list[str] | None = None,
) -> MailContent:
    language = current_language().split("-")[0] or "fr"
    direction = "rtl" if language in _RIGHT_TO_LEFT else "ltr"
    align = "right" if direction == "rtl" else "left"
    blocks: list[str] = []
    if code:
        # Les chiffres restent dans leur ordre, de gauche à droite, quelle que soit la langue.
        cells = "".join(
            f'<td width="16.6%" align="center" style="padding:0 3px;">'
            f'<div style="background:#F4F2FE;border-radius:10px;'
            f'padding:12px 0;font-family:{_FONT};font-size:28px;font-weight:600;line-height:34px;color:#3B2A9E;">'
            f"{escape(digit)}</div></td>"
            for digit in code
        )
        blocks.append(
            f'<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" dir="ltr"><tr>'
            f"{cells}</tr></table>"
        )
    if box:
        lines = "<br>".join(escape(line) for line in box)
        blocks.append(
            f'<div style="background:#F4F2FE;border-radius:12px;padding:14px 16px;font-family:{_FONT};font-size:15px;'
            f'line-height:22px;color:#3B2A9E;font-weight:500;">{lines}</div>'
        )
    if items:
        rows = "".join(
            f'<tr><td valign="top" style="padding:0 0 10px 0;width:18px;font-family:{_FONT};font-size:15px;'
            f'line-height:22px;color:#9B5FD6;">•</td><td style="padding:0 0 10px 0;font-family:{_FONT};font-size:15px;'
            f'line-height:22px;color:#0A0A0B;">{escape(item)}</td></tr>'
            for item in items
        )
        blocks.append(f'<table role="presentation" cellpadding="0" cellspacing="0" border="0">{rows}</table>')
    html = f"""<!doctype html>
<html lang="{language}" dir="{direction}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light only">
<meta name="supported-color-schemes" content="light">
<title>{escape(title)}</title>
</head>
<body style="margin:0;padding:0;background:#ECECE8;">
<div style="display:none;max-height:0;overflow:hidden;opacity:0;">{escape(lead)}</div>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background:#ECECE8;">
<tr><td align="center" style="padding:32px 16px;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" dir="{direction}"
 style="max-width:480px;background:#FFFFFF;border-radius:16px;">
<tr><td style="padding:32px 28px 26px 28px;text-align:{align};font-family:{_FONT};color:#0A0A0B;">
<table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr>
<td style="padding:0;"><img src="cid:lion" width="36" height="36" alt="" style="display:block;border:0;"></td>
<td style="padding:0 10px;font-family:{_FONT};font-size:17px;font-weight:600;letter-spacing:3px;
 color:#0A0A0B;">Diniz</td>
</tr></table>
<h1 style="margin:30px 0 8px 0;font-family:{_FONT};font-size:24px;line-height:31px;font-weight:600;
 letter-spacing:-0.4px;
 color:#0A0A0B;">{escape(title)}</h1>
<p style="margin:0 0 22px 0;font-family:{_FONT};font-size:15px;line-height:22px;color:#52525B;">{escape(lead)}</p>
{"".join(blocks)}
<p style="margin:26px 0 0 0;padding-top:16px;border-top:1px solid #E4E4E0;font-family:{_FONT};font-size:12px;
 line-height:18px;color:#6B6B73;">{escape(note)}{"" if note == _tagline() else "<br>" + escape(_tagline())}</p>
</td></tr>
</table>
</td></tr>
</table>
</body>
</html>"""
    text_parts = [title, lead, code, *(box or []), *(f"• {item}" for item in items or []), note, _tagline()]
    text = "\n\n".join(part for part in dict.fromkeys(text_parts) if part)
    return MailContent(subject=subject, text=text, html=html, images={"lion": LION})


def _date(moment: datetime) -> str:
    return moment.strftime("%d/%m/%Y")


def _masked(address: str) -> str:
    """« ma•••@gmail.com » : assez pour reconnaître son adresse, pas assez pour la lire en entier."""
    local, _, domain = address.partition("@")
    return f"{local[:2]}•••@{domain}" if domain else address
