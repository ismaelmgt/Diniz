"""Hachage des mots de passe : scrypt (bibliothèque standard), sel aléatoire, comparaison à temps constant.

Format stocké : « scrypt$n$r$p$sel$empreinte » (sel et empreinte en base64). Les paramètres sont gardés
avec l'empreinte pour pouvoir les durcir plus tard sans invalider les anciens mots de passe.
"""

import base64
import hashlib
import hmac
import secrets

# 2**15 : environ 45 ms par essai et 32 Mio de mémoire, ce qui ralentit d'autant une attaque sur une base volée. Les
# empreintes plus anciennes (2**14) restent valables et sont refaites à la connexion suivante.
_N, _R, _P, _DKLEN = 2**15, 8, 1, 64
_MAXMEM = 128 * 1024 * 1024


def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    digest = hashlib.scrypt(password.encode(), salt=salt, n=_N, r=_R, p=_P, dklen=_DKLEN, maxmem=_MAXMEM)
    return "$".join(
        ["scrypt", str(_N), str(_R), str(_P), base64.b64encode(salt).decode(), base64.b64encode(digest).decode()]
    )


def verify_password(password: str, stored: str | None) -> bool:
    """Vrai si le mot de passe correspond. Sans empreinte enregistrée, calcule quand même un hachage
    (même durée de réponse qu'un compte existant : on ne révèle pas quels identifiants existent)."""
    if not stored:
        hashlib.scrypt(password.encode(), salt=b"\0" * 16, n=_N, r=_R, p=_P, dklen=_DKLEN, maxmem=_MAXMEM)
        return False
    try:
        scheme, n, r, p, salt_b64, digest_b64 = stored.split("$")
    except ValueError:
        return False
    if scheme != "scrypt":
        return False
    expected = base64.b64decode(digest_b64)
    digest = hashlib.scrypt(
        password.encode(),
        salt=base64.b64decode(salt_b64),
        n=int(n),
        r=int(r),
        p=int(p),
        dklen=len(expected),
        maxmem=_MAXMEM,
    )
    return hmac.compare_digest(digest, expected)


def needs_rehash(stored: str | None) -> bool:
    """Vrai si l'empreinte a été faite avec des réglages plus faibles qu'aujourd'hui."""
    if not stored:
        return False
    parts = stored.split("$")
    return len(parts) != 6 or parts[0] != "scrypt" or (int(parts[1]), int(parts[2]), int(parts[3])) < (_N, _R, _P)


# Les mots de passe d'au moins 10 caractères qu'on retrouve en tête des fuites (en minuscules).
_COMMON = frozenset(
    {
        "1234567890",
        "0123456789",
        "0987654321",
        "1234567891",
        "12345678910",
        "1234554321",
        "1122334455",
        "123456789a",
        "a123456789",
        "123456789q",
        "1q2w3e4r5t",
        "1q2w3e4r5t6y",
        "1qaz2wsx3edc",
        "zaq12wsxcde",
        "qwertyuiop",
        "azertyuiop",
        "asdfghjkl;",
        "qwerty1234",
        "azerty1234",
        "azerty123456",
        "qwerty123456",
        "password12",
        "password123",
        "password1234",
        "password!1",
        "passw0rd123",
        "motdepasse",
        "motdepasse1",
        "motdepasse123",
        "iloveyou12",
        "iloveyou123",
        "jetaime1234",
        "soleil1234",
        "bonjour1234",
        "football12",
        "football123",
        "princesse1",
        "chocolat12",
        "superman12",
        "welcome123",
        "abcdefghij",
        "abcd123456",
        "abc1234567",
        "1234qwerty",
        "1234azerty",
        "letmein123",
        "trustno1234",
        "changeme123",
        "administrator",
        "admin12345",
        "admin123456",
        "marseille13",
        "liverpool1",
        "dragon1234",
        "baseball12",
        "1111111111",
    }
)
_RUNS = (
    "0123456789012345678901234567890",
    "abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyz",
    "azertyuiopqsdfghjklmwxcvbnazertyuiop",
    "qwertyuiopasdfghjklzxcvbnmqwertyuiop",
)


def too_easy(password: str, handle: str = "") -> bool:
    """Un mot de passe trop facile à deviner : très courant, une seule touche, une suite du clavier, ou
    l'identifiant lui-même."""
    low = password.lower()
    squeezed = low.replace(" ", "")
    if low in _COMMON or squeezed in _COMMON or len(set(squeezed)) <= 2:
        return True
    if any(squeezed in run or squeezed in run[::-1] for run in _RUNS):
        return True
    return len(handle) >= 4 and handle.lower() in squeezed and len(squeezed) - len(handle) < 6
