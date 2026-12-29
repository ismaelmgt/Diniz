"""Le compte de ce que Diniz consomme des services payés à l'usage (Sightengine), jour par jour."""

from pathlib import Path

from app.core.usage import UsageBook


def test_usage_book_counts_today_and_month(tmp_path: Path) -> None:
    book = UsageBook(tmp_path / "usage.json")
    assert (book.today("sightengine"), book.month("sightengine")) == (0, 0)
    book.add("sightengine", 2)
    book.add("sightengine", 1)
    book.add("sightengine", 0)  # rien n'est compté
    again = UsageBook(tmp_path / "usage.json")  # le compte survit au redémarrage du serveur
    assert (again.today("sightengine"), again.month("sightengine")) == (3, 3)
    assert again.today("deepl") == 0
