from pydantic import BaseModel

from app.shared.domains import ArtDomain


class DomainOut(BaseModel):
    id: ArtDomain
    label: str
