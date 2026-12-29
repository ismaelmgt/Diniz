"""Le serveur répond dans la langue de l'app (en-tête Accept-Language), en français par défaut ; chaque message écrit
pour quelqu'un a sa traduction dans chaque langue (l'utilisateur, 2026-11-22 : « il faut que n'importe qui puisse
accéder à l'app », et penser aux textes à venir)."""

import sys
import uuid
from pathlib import Path

from httpx import AsyncClient

from app.core.i18n import language_of, tr, use_language
from tests.conftest import SignUp, upload_image

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools" / "i18n"))
import server_check  # type: ignore[import-not-found]


def test_every_message_has_its_translations() -> None:
    """Un message ajouté sans traduction fait échouer les essais : python3 tools/i18n/server_check.py dit lequel."""
    assert server_check.problems() == []


def test_the_language_follows_the_app() -> None:
    ours = ("fr", "en", "es", "ar", "pt-BR", "pt-PT", "zh-Hans", "zh-Hant", "nb")
    assert language_of("ar-MA,ar;q=0.9,fr;q=0.8", ours) == "ar"
    assert language_of("kl-GL,kl;q=0.9,en;q=0.8", ours) == "en"  # la première de nos langues
    assert language_of("en;q=0.2, es;q=0.9", ours) == "es"
    assert language_of("", ours) == "fr" and language_of(None, ours) == "fr" and language_of("kl", ours) == "fr"
    # Les codes régionaux et anciens : la langue la plus précise qui existe.
    assert language_of("pt-BR", ours) == "pt-BR" and language_of("pt-PT", ours) == "pt-PT"
    assert language_of("pt", ours) == "pt-BR" and language_of("pt-AO", ours) == "pt-BR"
    assert language_of("zh-Hant-TW", ours) == "zh-Hant" and language_of("zh-TW", ours) == "zh-Hant"
    assert language_of("zh-CN", ours) == "zh-Hans" and language_of("no-NO", ours) == "nb"


def test_a_message_keeps_its_values_in_every_language() -> None:
    try:
        use_language("ar")
        assert tr("Aucun compte « {handle} ».", handle="lina") == "لا يوجد حساب «lina»."
        assert tr("Une phrase que personne n'a traduite.") == "Une phrase que personne n'a traduite."
    finally:
        use_language("fr")


async def test_errors_come_back_in_the_language_of_the_app(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    missing = f"/v1/drafts/{uuid.uuid4()}"
    for header, expected in (
        ({}, "Ce brouillon n'existe pas."),
        ({"Accept-Language": "en-US,en;q=0.9"}, "This draft doesn't exist."),
        ({"Accept-Language": "es-ES"}, "Este borrador no existe."),
        ({"Accept-Language": "ar"}, "هذه المسودة غير موجودة."),
        ({"Accept-Language": "ka-GE"}, "Ce brouillon n'existe pas."),
    ):
        response = await client.get(missing, headers={**lina, **header})
        assert response.status_code == 404 and response.json()["message"] == expected
    # Un message avec une partie variable : traduit, la valeur en place.
    response = await client.post(
        "/v1/battles",
        json={"domain": "cinema", "theme": "Lumière", "duration_hours": 24, "invitees": ["personne"]},
        headers={**lina, "Accept-Language": "en"},
    )
    assert response.json()["message"] == "No account “personne”."


async def test_the_feed_explains_itself_in_the_language_of_the_app(client: AsyncClient, sign_up: SignUp) -> None:
    lina = await sign_up("lina")
    media_id = await upload_image(client, lina)
    created = await client.post(
        "/v1/contents", json={"domain": "photo", "title": "Bleu", "media_id": media_id}, headers=lina
    )
    assert created.status_code == 201, created.text
    items = (await client.get("/v1/feed/recent", headers={"Accept-Language": "en"})).json()
    assert items and all(item["why"].startswith("Recent feed:") for item in items)
    items = (await client.get("/v1/feed/recent")).json()
    assert items[0]["why"].startswith("Fil Récent :")


def test_automatic_translation_keeps_what_must_not_change() -> None:
    """La traduction automatique (tools/i18n/translate.py) protège les emplacements, les noms et les espaces : on
    simule ici les réponses de DeepL, sans rien envoyer."""
    import translate  # type: ignore[import-not-found]

    # Chaque emplacement part avec une valeur d'exemple, que DeepL place et accorde ; il revient tel quel.
    p = translate.protect(" published “%@”")
    assert p.lead == " " and p.xml == 'published “<x i="0">X1</x>”'
    assert translate.restore('hat „<x i="0">X1</x>“ veröffentlicht', p) == " hat „%@“ veröffentlicht"
    # Une forme de pluriel part avec un nombre de sa catégorie (few : 3) ; un second nombre prend 12.
    assert translate.protect("%lld works", "3").xml == '<x i="0">3</x> works'
    assert translate.protect("Photo %lld of %lld", "1").xml == 'Photo <x i="0">1</x> of <x i="1">12</x>'
    assert translate.protect("{n} MB at most.").xml == '<x i="0">12</x> MB at most.'
    assert translate.protect("%lld%% done").xml == '<x i="0">12</x><x i="1">%</x> done'
    # L'ordre change (japonais) : les emplacements deviennent numérotés, pour que chaque valeur garde sa place ;
    # déjà numérotés dans l'anglais, ils gardent leur numéro.
    p = translate.protect("%@ by %@")
    assert translate.restore('<x i="1">X2</x>の<x i="0">X1</x>', p) == "%2$@の%1$@"
    p = translate.protect("%2$@ by %1$@")
    assert translate.restore('<x i="1">X2</x>の<x i="0">X1</x>', p) == "%1$@の%2$@"
    p = translate.protect("No account “{handle}”.")
    assert translate.restore('Kein Konto „<x i="0">X1</x>“.', p) == "Kein Konto „{handle}“."
    # Gras, noms, échappements : rendus tels quels ; une espace glissée dans le gras en ressort.
    p = translate.protect("Start\na project on **your Collab side** & Diniz < all")
    assert p.xml == "Start<br/>a project on <b>your <k>Collab</k> side</b> &amp; <k>Diniz</k> &lt; all"
    assert translate.restore(p.xml, p) == "Start\na project on **your Collab side** & Diniz < all"
    p = translate.protect("The work joins **your Collab sides**.")
    assert translate.restore("Das Werk kommt zu <b>deinen Collab-Seiten </b>dazu.", p) == (
        "Das Werk kommt zu **deinen Collab-Seiten** dazu."
    )
    # Un retour à la ligne perdu revient au milieu, sauf dans une langue qui n'écrit pas d'espaces.
    p = translate.protect("Start\na project")
    assert translate.restore("Ein Projekt starten", p) == "Ein Projekt\nstarten"
    assert translate.restore("プロジェクトを始める", p, spaced=False) == "プロジェクトを始める"
    p = translate.protect("%lld of %lld")
    try:
        translate.restore('<x i="0">12</x> von', p)
    except ValueError:
        pass
    else:
        raise AssertionError("un emplacement perdu doit faire refuser la traduction")
    # DeepL lit les valeurs d'exemple et range parfois avec elles ce qui les suit : c'est gardé autour de l'emplacement
    # (« 12 Stellen », « 12件 », « X1を »). Une valeur changée fait refuser la traduction ; un nombre remis en forme
    # (« 2,5 ») passe. Une balise perdue, sa valeur restée seule dans le texte, est retrouvée.
    p = translate.protect("%lld spots")
    assert translate.restore('<x i="0">12 Stellen</x>', p) == "%lld Stellen"
    assert translate.restore('<x i="0">12件</x>のスポット', p, spaced=False) == "%lld件のスポット"
    assert (
        translate.restore('<x i="0">X1を</x>フォロー', translate.protect("Follow %@"), spaced=False) == "%@をフォロー"
    )
    assert translate.restore("没有与“X1”匹配的账户。", translate.protect("No account matches “%@”."), spaced=False) == (
        "没有与“%@”匹配的账户。"
    )
    try:
        translate.restore('<x i="0">zwölf</x> Stellen', p)
    except ValueError:
        pass
    else:
        raise AssertionError("une valeur d'exemple changée doit faire refuser la traduction")
    assert translate.restore('<x i="0">2,5</x> MB', translate.protect("%.1f MB")) == "%.1f MB"
    # DeepL range parfois les guillemets avec la valeur, dans sa balise : ils sont gardés autour de l'emplacement.
    p = translate.protect(" published “%@”")
    assert translate.restore('veröffentlicht <x i="0">„X1“</x>', p) == " veröffentlicht „%@“"
    assert translate.restore('Kein Konto namens <x i="0">„X1</x>“.', p) == " Kein Konto namens „%@“."
    # Une espace insécable entre un nombre et son mot (« 4 suites » jamais coupé) revient, même si DeepL l'a perdue.
    p = translate.protect("%lld\u00a0continuations")
    assert translate.restore('<x i="0">12</x> Fortsetzungen', p) == "%lld\u00a0Fortsetzungen"
    # Ce qui semble mal revenu est repéré (puis retenté) ; une langue sans espaces peut coller une valeur à un mot.
    assert translate.doubt("Photo %lld of %lld", "Foto auf%lld %lld", "de") == "emplacement collé à un mot"
    assert translate.doubt("Photo %lld of %lld", "写真%lld/%lld", "ja") is None
    assert translate.doubt(" published “%@”", " hat „“%@", "de") == "guillemets vides"
    assert translate.deepl_code("fil") == "TL" and translate.deepl_code("pt-BR") == "PT-BR"
    # Une apostrophe brute juste après une balise fait couper la phrase à DeepL : elle part en entité.
    p = translate.protect("%@'s account (@%@)")
    assert p.xml == '<x i="0">X1</x>&apos;s account (@<x i="1">X2</x>)'
    assert translate.restore(p.xml, p) == "%@'s account (@%@)"
    assert translate.restore('Konto von <x i="0">X1</x> (@<x i="1">X2</x>)', p) == "Konto von %@ (@%@)"


def test_automatic_translation_retries_then_keeps_the_english() -> None:
    """Un texte abîmé par DeepL est retenté (emplacements tels quels, puis depuis le français) ; s'il l'est encore, il
    garde l'anglais, signalé à relire : une langue arrive toujours entière, rien de payé n'est jeté."""
    import translate

    class FakeDeepL:
        """(source, texte envoyé) → réponse ; un texte sans réponse prévue revient tel quel."""

        def __init__(self, answers: dict[tuple[str, str], str]) -> None:
            self.answers = answers
            self.sent: list[tuple[str, str]] = []

        def translate(self, texts: list[str], target: str, source: str = "en", cache: object = None) -> list[str]:
            self.sent += [(source, t) for t in texts]
            return [self.answers.get((source, t), t) for t in texts]

    ok = translate.Job("Bonjour", "Hello", "Bonjour")
    saved = translate.Job("Compte de %@ (@%@)", "%@'s account (@%@)", "Compte de %@ (@%@)")
    lost = translate.Job("Photo %lld sur %lld", "Photo %lld of %lld", "Photo %lld sur %lld")
    fake = FakeDeepL(
        {
            ("en", "Hello"): "Hallo",
            # L'anglais revient coupé deux fois ; le français passe.
            ("en", '<x i="0">X1</x>&apos;s account (@<x i="1">X2</x>)'): '<x i="0">X1</x>',
            ("en", '<x i="0">%@</x>&apos;s account (@<x i="1">%@</x>)'): '<x i="0">%@</x>',
            ("fr", 'Compte de <x i="0">X1</x> (@<x i="1">X2</x>)'): 'Profil von <x i="0">X1</x> (@<x i="1">X2</x>)',
            # Celui-ci perd un emplacement à chaque essai.
            ("en", 'Photo <x i="0">12</x> of <x i="1">12</x>'): 'Foto <x i="0">12</x>',
            ("en", 'Photo <x i="0">%lld</x> of <x i="1">%lld</x>'): 'Foto <x i="0">%lld</x>',
            ("fr", 'Photo <x i="0">12</x> sur <x i="1">12</x>'): 'Foto <x i="1">12</x>',
        }
    )
    done, doubtful = translate.run(fake, [ok, saved, lost], "de")
    assert done == {ok: "Hallo", saved: "Profil von %@ (@%@)", lost: "Photo %lld of %lld"}
    assert [(job, reason) for job, _, reason in doubtful] == [(lost, "gardée en anglais, DeepL l'abîmait")]
    # « Hello », revenu net, n'est parti qu'une fois ; seuls les deux textes abîmés sont allés jusqu'au français.
    assert [source for source, text in fake.sent if text == "Hello"] == ["en"]
    assert [source for source, _ in fake.sent].count("fr") == 2

    # Les libellés courts partent en liste avec leurs voisins d'écran (« Light » y devient Hell, pas Leicht) ; ils
    # gardent les capitales de l'anglais ; celui que la liste perd repart seul.
    light = translate.Job("Clair", "Light", "Clair")
    dark = translate.Job("Sombre", "Dark", "Sombre")
    header = translate.Job("THÈME", "THEME", "THÈME")
    lost = translate.Job("Système", "System", "Système")
    screens = dict.fromkeys(["Clair", "Sombre", "THÈME", "Système"], "SettingsPages.swift")
    fake = FakeDeepL(
        {
            ("en", '<l i="0">Light</l>, <l i="1">Dark</l>, <l i="2">System</l>, <l i="3">THEME</l>'): (
                '<l i="0">Hell</l>, <l i="1">dunkel</l>, <l i="3">Design</l>'
            ),
            ("en", "System"): "System",
        }
    )
    done, doubtful = translate.run(fake, [light, dark, header, lost], "de", screens=screens)
    assert done == {light: "Hell", dark: "Dunkel", header: "DESIGN", lost: "System"}
    assert doubtful == []


def test_automatic_translation_retries_a_label_left_in_english() -> None:
    """Un libellé que DeepL laisse en anglais (« Clear ») est retenté depuis le français (« Effacer » → « Löschen ») ;
    un mot qui se dit pareil (« Studio ») reste, sans être signalé ; « iPhone » garde sa minuscule en tête."""
    import translate

    class FakeDeepL:
        def translate(self, texts: list[str], target: str, source: str = "en", cache: object = None) -> list[str]:
            answers = {
                ("en", '<l i="0">Clear</l>, <l i="1">Same as iPhone</l>, <l i="2">Studio</l>'): (
                    '<l i="0">Clear</l>, <l i="1">iPhoneと同じ</l>, <l i="2">Studio</l>'
                ),
                ("fr", "Effacer"): "Löschen",
            }
            return [answers.get((source, t), t) for t in texts]

    clear = translate.Job("Effacer", "Clear", "Effacer")
    iphone = translate.Job("Effacer2", "Same as iPhone", "Comme l'iPhone")
    studio = translate.Job("Effacer3", "Studio", "Atelier")
    screens = dict.fromkeys(["Effacer", "Effacer2", "Effacer3"], "SettingsPages.swift")
    done, doubtful = translate.run(FakeDeepL(), [clear, iphone, studio], "de", screens=screens)
    assert done == {clear: "Löschen", iphone: "iPhoneと同じ", studio: "Studio"}
    assert doubtful == []
