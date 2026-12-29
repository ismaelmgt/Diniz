"""Les produits de Diniz, mêmes identifiants sur l'App Store et sur Google Play."""

# Abonnement Collab (un même groupe « Collab ») → son offre.
SUBSCRIPTIONS = {"app.diniz.collab.mensuel": "mensuel", "app.diniz.collab.annuel": "annuel"}
# Sur Google Play : un seul abonnement, deux offres de base (mensuel, annuel).
GOOGLE_SUBSCRIPTION = "app.diniz.collab"

# Licences (achats consommables) : palier → prix en centimes d'euro.
PERSONAL_TIERS = {"p299": 299, "p499": 499, "p999": 999}
COMMERCIAL_TIERS = {"c1999": 1999, "c4999": 4999, "c9999": 9999}
LICENCE_PREFIX = "app.diniz.licence."


def licence_product(tier: str) -> str:
    return LICENCE_PREFIX + tier


def is_subscription(product_id: str) -> bool:
    return product_id in SUBSCRIPTIONS or product_id == GOOGLE_SUBSCRIPTION


def is_licence(product_id: str) -> bool:
    tier = product_id.removeprefix(LICENCE_PREFIX)
    return product_id.startswith(LICENCE_PREFIX) and (tier in PERSONAL_TIERS or tier in COMMERCIAL_TIERS)
