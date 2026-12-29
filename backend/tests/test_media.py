from io import BytesIO

from httpx import AsyncClient
from PIL import Image

from tests.conftest import SignUp, png_bytes, upload_image


async def test_image_upload_extracts_size_and_dominant_color(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    response = await client.post(
        "/v1/media", files={"file": ("x.png", png_bytes((18, 50, 47), (120, 80)), "image/png")}, headers=creator
    )
    assert response.status_code == 201
    media = response.json()
    assert media["kind"] == "image"
    assert (media["width"], media["height"]) == (120, 80)
    assert media["dominant_color"] == "#12322F"


async def test_uploaded_file_is_served_with_range_support(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    media = (
        await client.post("/v1/media", files={"file": ("x.png", png_bytes(), "image/png")}, headers=creator)
    ).json()
    partial = await client.get(media["url"], headers={"Range": "bytes=0-9"})
    assert partial.status_code == 206
    assert len(partial.content) == 10


async def test_video_upload_is_accepted(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    response = await client.post(
        "/v1/media",
        files={"file": ("clip.mp4", b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 64, "video/mp4")},
        headers=creator,
    )
    assert response.status_code == 201
    assert response.json()["kind"] == "video"


async def test_unsupported_type_is_rejected(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    response = await client.post(
        "/v1/media", files={"file": ("doc.pdf", b"%PDF-1.4", "application/pdf")}, headers=creator
    )
    assert response.status_code == 415
    assert response.json()["code"] == "media_non_supporte"


async def test_unreadable_image_is_rejected(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    response = await client.post("/v1/media", files={"file": ("x.png", b"pas une image", "image/png")}, headers=creator)
    assert response.status_code == 415


async def test_upload_requires_a_connection(client: AsyncClient) -> None:
    response = await client.post("/v1/media", files={"file": ("x.png", png_bytes(), "image/png")})
    assert response.status_code == 401


async def test_cannot_publish_someone_elses_media(client: AsyncClient, sign_up: SignUp) -> None:
    owner, other = await sign_up("proprietaire"), await sign_up("autre")
    media_id = await upload_image(client, owner)
    response = await client.post(
        "/v1/contents", json={"domain": "cinema", "title": "Volé", "media_id": media_id}, headers=other
    )
    assert response.status_code == 404


async def test_feed_items_carry_their_media(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    media_id = await upload_image(client, creator, color=(74, 22, 25))
    await client.post("/v1/contents", json={"domain": "cinema", "title": "Clip", "media_id": media_id}, headers=creator)
    [item] = (await client.get("/v1/feed/recent")).json()
    assert item["content"]["media"]["kind"] == "image"
    assert item["content"]["media"]["dominant_color"] == "#4A1619"


async def test_generic_content_type_falls_back_to_the_file_extension(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    response = await client.post(
        "/v1/media", files={"file": ("photo.png", png_bytes(), "application/octet-stream")}, headers=creator
    )
    assert response.status_code == 201
    assert response.json()["kind"] == "image"


async def test_photos_are_served_as_light_webp_and_the_original_is_kept(client: AsyncClient, sign_up: SignUp) -> None:
    creator = await sign_up("createur")
    media = (
        await client.post(
            "/v1/media", files={"file": ("grand.png", png_bytes(size=(3200, 2400)), "image/png")}, headers=creator
        )
    ).json()
    assert media["url"].endswith(".display.webp") and (media["width"], media["height"]) == (3200, 2400)
    served = await client.get(media["url"])
    assert served.status_code == 200 and served.content[8:12] == b"WEBP"
    with Image.open(BytesIO(served.content)) as display:
        assert display.size == (1600, 1200)
    # L'archive garde le fichier d'origine.
    archive = await client.get("/v1/me/archive.zip", headers=creator)
    assert archive.status_code == 200
