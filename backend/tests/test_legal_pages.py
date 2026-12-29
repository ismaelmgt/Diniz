"""Les textes légaux en page web publique (l'App Store demande l'adresse de la politique de confidentialité)."""

from httpx import AsyncClient


async def test_legal_texts_are_public_web_pages(client: AsyncClient) -> None:
    for page in ("confidentialite", "conditions", "mentions"):
        response = await client.get(f"/v1/legal/{page}/page")
        assert response.status_code == 200
        assert response.headers["content-type"].startswith("text/html")
        assert "<h1>" in response.text and "Diniz" in response.text
        # Plus aucun passage à remplir entre crochets.
        assert "[" not in response.text.split("<main>")[1]
    assert (await client.get("/v1/legal/inconnue/page")).status_code == 422


async def test_the_web_page_escapes_the_text(client: AsyncClient) -> None:
    text = (await client.get("/v1/legal/confidentialite/page")).text
    assert "<strong>" in text and "**" not in text
