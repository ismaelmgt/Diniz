"""Motivations types du moniteur : pour chaque motif, la règle et une phrase déjà écrites, que le modérateur garde ou
change. Elles reprennent les interdits des conditions d'utilisation (« Ce qui est interdit »), sans rien y ajouter.

Gardées en base en français ; une motivation laissée telle quelle est traduite à la lecture, comme celles de l'examen
automatique (l'auteur la lit dans sa langue). Une motivation changée est lue telle qu'elle a été écrite.
"""

from dataclasses import dataclass

from app.core.i18n import N_, tr
from app.modules.moderation.schemas import ModerationAction, TargetKind, TemplateOut, TemplatesOut
from app.modules.reports.schemas import ReportReason

W, A, S, M = TargetKind.WORK, TargetKind.ACCOUNT, TargetKind.SOUND, TargetKind.MESSAGE
Act = ModerationAction
R = ReportReason


@dataclass(frozen=True)
class Template:
    key: str
    label: str
    kinds: tuple[TargetKind, ...]
    actions: tuple[ModerationAction, ...]
    reason: ReportReason
    rule: str
    statement: str


TEMPLATES: tuple[Template, ...] = (
    # ─── Retirer une œuvre ───
    Template(
        "sexual",
        N_("Sexuel explicite"),
        (W,),
        (Act.REMOVE,),
        R.INAPPROPRIATE,
        N_("Règles de Diniz : pas de contenu sexuel explicite"),
        N_(
            "Ton œuvre a été retirée : elle montre un contenu sexuel explicite, ce que les règles de Diniz n'acceptent "
            "pas."
        ),
    ),
    Template(
        "violence",
        N_("Violence choquante"),
        (W,),
        (Act.REMOVE,),
        R.INAPPROPRIATE,
        N_("Règles de Diniz : pas de violence réelle choquante"),
        N_(
            "Ton œuvre a été retirée : elle montre une violence réelle choquante, ce que les règles de Diniz "
            "n'acceptent pas."
        ),
    ),
    Template(
        "hate",
        N_("Harcèlement ou haine"),
        (W,),
        (Act.REMOVE,),
        R.HARASSMENT,
        N_("Règles de Diniz : ni harcèlement, ni menaces, ni haine"),
        N_(
            "Ton œuvre a été retirée : elle harcèle ou menace une personne, ou vise un groupe avec haine, ce que les "
            "règles de Diniz n'acceptent pas."
        ),
    ),
    Template(
        "rights",
        N_("Droits d'autrui"),
        (W,),
        (Act.REMOVE,),
        R.RIGHTS,
        N_("Règles de Diniz : ne publier que ce qu'on a le droit de publier"),
        N_("Ton œuvre a été retirée : elle reprend l'œuvre d'une autre personne sans en avoir le droit."),
    ),
    Template(
        "spam",
        N_("Spam ou publicité"),
        (W,),
        (Act.REMOVE,),
        R.SPAM,
        N_("Règles de Diniz : ni spam ni publicité cachée"),
        N_(
            "Ton œuvre a été retirée : c'est du spam ou une publicité cachée, ce que les règles de Diniz n'acceptent "
            "pas."
        ),
    ),
    Template(
        "illegal",
        N_("Contenu illégal"),
        (W,),
        (Act.REMOVE,),
        R.ILLEGAL,
        N_("Règles de Diniz : pas de contenu illégal"),
        N_("Ton œuvre a été retirée : son contenu est illégal, ce que les règles de Diniz n'acceptent pas."),
    ),
    # ─── Flouter une œuvre ───
    Template(
        "nudity",
        N_("Nudité non sexuelle"),
        (W,),
        (Act.BLUR,),
        R.INAPPROPRIATE,
        N_("Règles de Diniz : nudité non sexuelle permise, derrière un avertissement"),
        N_(
            "Ton œuvre reste en ligne, floutée derrière un avertissement : elle montre une nudité non sexuelle, "
            "permise sur Diniz."
        ),
    ),
    Template(
        "violence_blurred",
        N_("Violence à flouter"),
        (W,),
        (Act.BLUR,),
        R.INAPPROPRIATE,
        N_("Règles de Diniz : violence permise derrière un avertissement"),
        N_(
            "Ton œuvre reste en ligne, floutée derrière un avertissement : elle montre une violence que certains "
            "préfèrent ne pas voir."
        ),
    ),
    # ─── Un son ───
    Template(
        "sound_rights",
        N_("Droits d'autrui"),
        (S,),
        (Act.REMOVE, Act.MASK),
        R.RIGHTS,
        N_("Règles de Diniz : ne publier que ce qu'on a le droit de publier"),
        N_(
            "Ce son a été retiré de tes œuvres : il appartient à une autre personne et tu n'as pas le droit de le "
            "reprendre."
        ),
    ),
    # ─── Un compte, ou l'auteur d'un message ───
    Template(
        "harassment_warn",
        N_("Harcèlement"),
        (A, M),
        (Act.WARN,),
        R.HARASSMENT,
        N_("Règles de Diniz : ni harcèlement, ni menaces, ni haine"),
        N_(
            "Ceci est un avertissement : tu as harcelé ou menacé une autre personne, ce que les règles de Diniz "
            "n'acceptent pas. Si cela recommence, ton compte sera suspendu."
        ),
    ),
    Template(
        "spam_warn",
        N_("Spam"),
        (A, M),
        (Act.WARN,),
        R.SPAM,
        N_("Règles de Diniz : ni spam ni publicité cachée"),
        N_(
            "Ceci est un avertissement : tu envoies du spam ou de la publicité cachée, ce que les règles de Diniz "
            "n'acceptent pas. Si cela recommence, ton compte sera suspendu."
        ),
    ),
    Template(
        "harassment_suspend",
        N_("Harcèlement"),
        (A, M),
        (Act.SUSPEND,),
        R.HARASSMENT,
        N_("Règles de Diniz : ni harcèlement, ni menaces, ni haine"),
        N_(
            "Ton compte est suspendu : tu as harcelé ou menacé une autre personne, ce que les règles de Diniz "
            "n'acceptent pas."
        ),
    ),
    Template(
        "impersonation",
        N_("Usurpation d'identité"),
        (A,),
        (Act.WARN, Act.SUSPEND),
        R.IMPERSONATION,
        N_("Règles de Diniz : pas d'usurpation d'identité"),
        N_("Ton compte se fait passer pour une autre personne, ce que les règles de Diniz n'acceptent pas."),
    ),
    Template(
        "spam_suspend",
        N_("Spam"),
        (A, M),
        (Act.SUSPEND,),
        R.SPAM,
        N_("Règles de Diniz : ni spam ni publicité cachée"),
        N_(
            "Ton compte est suspendu : il envoie du spam ou de la publicité cachée, ce que les règles de Diniz "
            "n'acceptent pas."
        ),
    ),
    # ─── Rendre ───
    Template(
        "restore_work",
        N_("Œuvre conforme"),
        (W, S),
        (Act.RESTORE,),
        R.OTHER,
        N_("Règles de Diniz"),
        N_("Nous avons revu ton œuvre : elle respecte les règles de Diniz et elle est rendue telle quelle."),
    ),
    Template(
        "restore_account",
        N_("Suspension levée"),
        (A,),
        (Act.RESTORE,),
        R.OTHER,
        N_("Règles de Diniz"),
        N_("Ta suspension est levée : tu peux de nouveau publier et échanger sur Diniz."),
    ),
    # ─── Classer sans suite (seuls les signaleurs l'apprennent, sans la motivation) ───
    Template(
        "dismiss",
        N_("Rien d'interdit"),
        (W, A, S, M),
        (Act.DISMISS,),
        R.OTHER,
        "",
        N_("Après examen, ce qui a été signalé respecte les règles de Diniz : rien n'est retiré."),
    ),
)

APPEAL_UPHELD = N_(
    "Nous avons revu la décision avec ce que tu nous as écrit : elle est maintenue, pour la raison donnée au départ."
)
APPEAL_OVERTURNED = N_(
    "Nous avons revu la décision avec ce que tu nous as écrit : elle est levée. Merci de l'avoir contestée."
)


def templates_out() -> TemplatesOut:
    """Les motivations types. Les noms des puces sont dans la langue du modérateur ; règles et phrases restent en
    français, la langue où elles sont gardées (traduites à la lecture par l'auteur)."""
    decisions = [
        TemplateOut(
            key=t.key,
            label=tr(t.label),
            kinds=list(t.kinds),
            actions=list(t.actions),
            reason=t.reason,
            rule=t.rule,
            statement=t.statement,
        )
        for t in TEMPLATES
    ]
    return TemplatesOut(decisions=decisions, appeal_upheld=APPEAL_UPHELD, appeal_overturned=APPEAL_OVERTURNED)
