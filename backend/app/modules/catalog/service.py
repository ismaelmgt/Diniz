from app.modules.catalog.schemas import DomainOut
from app.shared.domains import ArtDomain


def list_domains(open_domains: list[str]) -> list[DomainOut]:
    """Salons ouverts, dans l'ordre configuré. Liste vide = tous les domaines, dans l'ordre par défaut."""
    domains = [ArtDomain(d) for d in open_domains] if open_domains else list(ArtDomain)
    return [DomainOut(id=d, label=d.label) for d in domains]
