import asyncio
import json
import urllib.parse
import urllib.request
from collections import OrderedDict
from typing import ClassVar

from app.modules.places.schemas import CityOut

# Villes du monde entier (OpenStreetMap), via Photon : gratuit, sans clé, sans données personnelles envoyées.
PHOTON_URL = "https://photon.komoot.io/api/"
USER_AGENT = "DINIZ/1.0"


class PlaceService:
    """Suggestions de villes pendant la saisie. Les réponses sont gardées en mémoire : même saisie, même réponse."""

    _cache: ClassVar[OrderedDict[str, list[CityOut]]] = OrderedDict()
    _CACHE_SIZE = 2000

    async def cities(self, query: str, limit: int = 6) -> list[CityOut]:
        needle = " ".join(query.split()).lower()
        if len(needle) < 2:
            return []
        if needle in self._cache:
            self._cache.move_to_end(needle)
            return self._cache[needle][:limit]
        try:
            found = await asyncio.to_thread(self._fetch, needle)
        except (OSError, ValueError):
            # Service de villes indisponible : la saisie libre reste possible.
            return []
        self._cache[needle] = found
        if len(self._cache) > self._CACHE_SIZE:
            self._cache.popitem(last=False)
        return found[:limit]

    @staticmethod
    def _fetch(needle: str) -> list[CityOut]:
        params = urllib.parse.urlencode({"q": needle, "limit": 10, "lang": "fr", "layer": "city"})
        request = urllib.request.Request(f"{PHOTON_URL}?{params}", headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=4) as response:
            features = json.load(response).get("features", [])
        seen: set[tuple[str, str, str]] = set()
        cities: list[CityOut] = []
        for feature in features:
            props = feature.get("properties", {})
            name, region, country = props.get("name", ""), props.get("state", ""), props.get("country", "")
            if not name or not country or (name, region, country) in seen:
                continue
            seen.add((name, region, country))
            cities.append(CityOut(name=name, region=region, country=country))
        return cities
