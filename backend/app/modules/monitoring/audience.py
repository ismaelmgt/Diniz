"""L'audience, le trafic et les revenus de Diniz, pour le Moniteur de l'équipe (Moniteur, section Diniz).

Tout est COMPTÉ à partir de ce que Diniz garde déjà ; rien n'est ajouté à la base, et rien de ce qui sort n'identifie
quelqu'un : des nombres par jour, des parts, jamais un identifiant, un nom ou une adresse.

- Un compte est ACTIF un jour s'il a, ce jour-là, regardé une œuvre (signal_work_views), publié, donné de l'aura, suivi
  quelqu'un, ou utilisé l'app (le dernier usage de chaque appareil seulement : il ne compte que pour ce dernier jour).
- La RÉTENTION à J+N d'une cohorte (les comptes créés une même semaine) : la part de ses comptes actifs au moins une
  fois N jours ou plus après leur création.
- Le TRAFIC : le journal d'accès JSON de Caddy (le trafic public, diniz.example.org), lu à la fin du fichier ; sans droit
  de lecture, c'est dit.
- Les REVENUS : les transactions App Store et Google Play vérifiées (store_transactions), en production ; le prix n'est
  connu que pour les licences (store/products.py) — les abonnements sont comptés, pas chiffrés.
"""

import json
import os
import re
from collections import Counter, defaultdict
from datetime import UTC, date, datetime, timedelta
from pathlib import Path

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.modules.aura.models import AuraGift
from app.modules.content.models import Content
from app.modules.follows.models import Follow
from app.modules.identity.service import IdentityService
from app.modules.monitoring.schemas import (
    AudienceOut,
    CohortOut,
    DayCount,
    FunnelStep,
    RouteOut,
    ShareCount,
    StoreRevenueOut,
    TrafficMinute,
    TrafficOut,
)
from app.modules.signals.models import WorkView
from app.modules.store.models import StoreTransaction
from app.modules.store.products import COMMERCIAL_TIERS, LICENCE_PREFIX, PERSONAL_TIERS, is_subscription

COHORTES = 8  # semaines de cohortes montrées
PALIERS = (1, 7, 14, 30)  # J+N de la rétention
FENETRE_MAX = 120  # jours lus au plus (90 de période + 30 de recul pour les cohortes)


def _jour(t: datetime) -> date:
    return (t if t.tzinfo else t.replace(tzinfo=UTC)).astimezone(UTC).date()


def _serie(compte: Counter[date], debut: date, fin: date) -> list[DayCount]:
    n = (fin - debut).days
    return [
        DayCount(day=debut + timedelta(days=i), count=compte.get(debut + timedelta(days=i), 0)) for i in range(n + 1)
    ]


def _part(n: int, total: int) -> float | None:
    return round(n / total, 4) if total else None


def appareil(device: str) -> str:
    """Le nom d'appareil d'une session, ramené à sa famille : « iOS », « Android », « Mac », « autre »."""
    d = device.lower()
    if "iphone" in d or "ipad" in d or "ios" in d:
        return "iOS"
    if "android" in d:
        return "Android"
    if "mac" in d:
        return "Mac"
    return "autre" if d else "inconnu"


async def audience(session: AsyncSession, days: int) -> AudienceOut:
    now = datetime.now(UTC)
    today = now.date()
    since_lu = now - timedelta(days=min(FENETRE_MAX, days + 30))
    debut = today - timedelta(days=days - 1)

    # ── les jours d'activité de chaque compte
    actif: dict[object, set[date]] = defaultdict(set)
    vus: set[object] = set()
    publies: set[object] = set()
    donne: set[object] = set()
    suivi: set[object] = set()
    for acc, t in (
        await session.execute(select(WorkView.account_id, WorkView.seen_at).where(WorkView.seen_at >= since_lu))
    ).all():
        if acc is not None:
            actif[acc].add(_jour(t))
            vus.add(acc)
    pubs: Counter[date] = Counter()
    for acc, t in (
        await session.execute(select(Content.creator_id, Content.created_at).where(Content.created_at >= since_lu))
    ).all():
        actif[acc].add(_jour(t))
        publies.add(acc)
        pubs[_jour(t)] += 1
    dons: Counter[date] = Counter()
    for acc, t in (
        await session.execute(select(AuraGift.giver_id, AuraGift.created_at).where(AuraGift.created_at >= since_lu))
    ).all():
        actif[acc].add(_jour(t))
        donne.add(acc)
        dons[_jour(t)] += 1
    for acc, t in (
        await session.execute(select(Follow.follower_id, Follow.created_at).where(Follow.created_at >= since_lu))
    ).all():
        actif[acc].add(_jour(t))
        suivi.add(acc)
    appareils: Counter[str] = Counter()
    identite = IdentityService.for_session(session)
    for acc, t, dev in await identite.session_uses(since_lu):
        actif[acc].add(_jour(t))
        if _jour(t) >= today - timedelta(days=29):
            appareils[appareil(dev)] += 1

    par_jour: Counter[date] = Counter()
    for jours in actif.values():
        for j in jours:
            par_jour[j] += 1

    def actifs_entre(n: int) -> int:
        borne = today - timedelta(days=n - 1)
        return sum(1 for jours in actif.values() if any(j >= borne for j in jours))

    # ── les comptes, leurs créations, les cohortes
    comptes = await identite.account_creations()
    nouveaux: Counter[date] = Counter(_jour(c) for _, c in comptes)
    lundi = today - timedelta(days=today.weekday())
    cohortes: list[CohortOut] = []
    retention: dict[int, list[int]] = {n: [0, 0] for n in PALIERS}  # n → [retenus, éligibles], sur toutes les cohortes
    for k in range(COHORTES - 1, -1, -1):
        semaine = lundi - timedelta(weeks=k)
        membres = [(a, _jour(c)) for a, c in comptes if semaine <= _jour(c) < semaine + timedelta(days=7)]
        parts: dict[str, float | None] = {}
        for n in PALIERS:
            eligibles = [(a, c) for a, c in membres if c + timedelta(days=n) <= today]
            retenus = sum(1 for a, c in eligibles if any(j >= c + timedelta(days=n) for j in actif.get(a, ())))
            parts[str(n)] = _part(retenus, len(eligibles))
            retention[n][0] += retenus
            retention[n][1] += len(eligibles)
        cohortes.append(CohortOut(week=semaine, size=len(membres), retained=parts))

    # ── le parcours d'un nouvel utilisateur (les comptes créés dans la période)
    neufs = {a for a, c in comptes if _jour(c) >= debut}
    parcours = [
        FunnelStep(key="created", label="a créé son compte", count=len(neufs)),
        FunnelStep(key="watched", label="a regardé une œuvre", count=len(neufs & vus)),
        FunnelStep(key="published", label="a publié", count=len(neufs & publies)),
        FunnelStep(key="gave", label="a donné de l'aura", count=len(neufs & donne)),
        FunnelStep(key="followed", label="a suivi quelqu'un", count=len(neufs & suivi)),
    ]

    # ── les écrans (surfaces) où les œuvres sont vues, et les domaines publiés (les segments)
    surfaces = Counter(
        s
        for (s,) in (
            await session.execute(select(WorkView.surface).where(WorkView.seen_at >= now - timedelta(days=days)))
        ).all()
    )
    domaines = Counter(
        d
        for (d,) in (
            await session.execute(select(Content.domain).where(Content.created_at >= now - timedelta(days=days)))
        ).all()
    )

    def partage(c: Counter[str]) -> list[ShareCount]:
        return [ShareCount(key=k, count=v) for k, v in c.most_common()]

    return AudienceOut(
        days=days,
        generated_at=now,
        accounts_total=len(comptes),
        new_accounts=_serie(nouveaux, debut, today),
        active=_serie(par_jour, debut, today),
        publications=_serie(pubs, debut, today),
        aura_gifts=_serie(dons, debut, today),
        dau=actifs_entre(1),
        wau=actifs_entre(7),
        mau=actifs_entre(30),
        retention_d7=_part(*retention[7]),
        retention_d30=_part(*retention[30]),
        cohorts=cohortes,
        funnel=parcours,
        surfaces=partage(surfaces),
        domains=partage(domaines),
        devices=partage(appareils),
    )


# ── le trafic public : le journal JSON de Caddy
_ID = re.compile(
    r"/(?:[0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12}|[0-9a-f]{16,}|\d+)(?=/|$)", re.I
)
LECTURE_MAX = 20 * 1024 * 1024  # la fin du journal lue au plus (un fichier tourne à 20 Mo)


def route(uri: str) -> str:
    """Le chemin d'une requête, sans sa requête ni ses identifiants : « /v1/contents/{id}/aura »."""
    chemin = uri.split("?", 1)[0]
    if chemin.startswith("/media/"):
        return "/media/{fichier}"
    return _ID.sub("/{id}", chemin)


def _quantile(v: list[float], q: float) -> float:
    if not v:
        return 0.0
    s = sorted(v)
    return s[min(len(s) - 1, int(q * len(s)))]


def client(ua: str) -> str:
    u = ua.lower()
    if "android" in u or "okhttp" in u:
        return "Android"
    if "iphone" in u or "ipad" in u or "cfnetwork" in u or "darwin" in u:
        return "iOS"
    if "bot" in u or "crawl" in u or "spider" in u or "curl" in u or "python" in u:
        return "robots et outils"
    return "navigateur" if "mozilla" in u else "autre"


def trafic(chemin: str, minutes: int) -> TrafficOut:
    now = datetime.now(UTC)
    p = Path(chemin)
    if not p.exists():
        return TrafficOut(minutes=minutes, generated_at=now, readable=False, error=f"{chemin} n'existe pas")
    if not os.access(p, os.R_OK):
        return TrafficOut(
            minutes=minutes,
            generated_at=now,
            readable=False,
            error=f"{chemin} n'est pas lisible par le service Diniz (droits du journal de Caddy)",
        )
    taille = p.stat().st_size
    with p.open("rb") as f:
        if taille > LECTURE_MAX:
            f.seek(taille - LECTURE_MAX)
            f.readline()  # une ligne coupée au milieu
        lignes = f.read().splitlines()
    debut = now.timestamp() - minutes * 60
    par_minute: dict[int, list[tuple[float, int, int]]] = defaultdict(list)
    routes: dict[str, list[tuple[float, int]]] = defaultdict(list)
    codes: Counter[str] = Counter()
    clients: Counter[str] = Counter()
    durees: list[float] = []
    octets = 0
    for brute in lignes:
        try:
            e = json.loads(brute)
        except ValueError:
            continue
        ts = float(e.get("ts", 0))
        if ts < debut or "request" not in e:
            continue
        r = e["request"]
        st = int(e.get("status", 0))
        d = float(e.get("duration", 0.0)) * 1000
        sz = int(e.get("size", 0))
        par_minute[int(ts // 60)].append((d, st, sz))
        routes[route(str(r.get("uri", "")))].append((d, st))
        codes[f"{st // 100}xx"] += 1
        ua = (r.get("headers", {}).get("User-Agent") or [""])[0]
        clients[client(ua)] += 1
        durees.append(d)
        octets += sz
    total = len(durees)
    serie = [
        TrafficMinute(
            minute=datetime.fromtimestamp(m * 60, UTC),
            requests=len(v),
            errors=sum(1 for _, s, _ in v if s >= 500),
            p95_ms=round(_quantile([d for d, _, _ in v], 0.95), 1),
            bytes=sum(z for _, _, z in v),
        )
        for m, v in sorted(par_minute.items())
    ]
    pic = max(serie, key=lambda x: x.requests, default=None)
    les_routes = sorted(
        (
            RouteOut(
                route=k,
                requests=len(v),
                p50_ms=round(_quantile([d for d, _ in v], 0.5), 1),
                p95_ms=round(_quantile([d for d, _ in v], 0.95), 1),
                error_rate=round(sum(1 for _, s in v if s >= 500) / len(v), 4),
            )
            for k, v in routes.items()
        ),
        key=lambda r: (-r.error_rate, -r.requests),
    )[:40]
    return TrafficOut(
        minutes=minutes,
        generated_at=now,
        readable=True,
        requests=total,
        per_second=round(total / (minutes * 60), 2),
        peak_per_minute=pic.requests if pic else 0,
        peak_at=pic.minute if pic else None,
        p50_ms=round(_quantile(durees, 0.5), 1),
        p95_ms=round(_quantile(durees, 0.95), 1),
        error_rate=round(sum(m.errors for m in serie) / total, 4) if total else 0.0,
        bytes_out=octets,
        codes=[ShareCount(key=k, count=v) for k, v in sorted(codes.items())],
        clients=[ShareCount(key=k, count=v) for k, v in clients.most_common()],
        routes=les_routes,
        series=serie,
    )


# ── les revenus : les transactions vérifiées
def prix_licence(product_id: str) -> int | None:
    tier = product_id.removeprefix(LICENCE_PREFIX)
    return PERSONAL_TIERS.get(tier) or COMMERCIAL_TIERS.get(tier)


async def revenus(session: AsyncSession, days: int) -> StoreRevenueOut:
    now = datetime.now(UTC)
    today = now.date()
    debut = today - timedelta(days=days - 1)
    toutes = (await session.scalars(select(StoreTransaction))).all()
    prod = [t for t in toutes if t.environment == "Production"]
    essais = len(toutes) - len(prod)
    licences: Counter[date] = Counter()
    nouveaux_abos: Counter[date] = Counter()
    par_produit: Counter[str] = Counter()
    rembourses = 0
    periode = 0
    for t in prod:
        j = _jour(t.purchased_at)
        if j < debut:
            continue
        periode += 1
        par_produit[t.product_id] += 1
        if t.state == "refunded":
            rembourses += 1
            continue
        if is_subscription(t.product_id):
            nouveaux_abos[j] += 1
        elif (c := prix_licence(t.product_id)) is not None:
            licences[j] += c
    actifs = {
        t.original_transaction_id
        for t in prod
        if is_subscription(t.product_id)
        and t.state != "refunded"
        and t.revoked_at is None
        and (t.expires_at is None or t.expires_at > now)
    }
    return StoreRevenueOut(
        days=days,
        generated_at=now,
        production_transactions=len(prod),
        sandbox_transactions=essais,
        licences_cents=_serie(licences, debut, today),
        new_subscriptions=_serie(nouveaux_abos, debut, today),
        active_subscriptions=len(actifs),
        refunds=rembourses,
        refund_rate=_part(rembourses, periode),
        by_product=[ShareCount(key=k, count=v) for k, v in par_produit.most_common()],
    )
