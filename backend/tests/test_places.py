"""Suggestions de villes : la saisie interroge OpenStreetMap une fois, puis la réponse est gardée."""

from collections import OrderedDict

import pytest
from httpx import AsyncClient

from app.modules.places.schemas import CityOut
from app.modules.places.service import PlaceService
from tests.conftest import SignUp


async def test_city_suggestions(client: AsyncClient, sign_up: SignUp, monkeypatch: pytest.MonkeyPatch) -> None:
    calls: list[str] = []

    def fake_fetch(needle: str) -> list[CityOut]:
        calls.append(needle)
        return [CityOut(name="Casablanca", region="Casablanca-Settat", country="Maroc")]

    monkeypatch.setattr(PlaceService, "_fetch", staticmethod(fake_fetch))
    monkeypatch.setattr(PlaceService, "_cache", OrderedDict())
    lina = await sign_up("lina")
    assert (await client.get("/v1/places/cities", params={"q": "c"}, headers=lina)).json() == []
    found = (await client.get("/v1/places/cities", params={"q": "  Casab "}, headers=lina)).json()
    assert found == [{"name": "Casablanca", "region": "Casablanca-Settat", "country": "Maroc"}]
    await client.get("/v1/places/cities", params={"q": "casab"}, headers=lina)
    assert calls == ["casab"]
