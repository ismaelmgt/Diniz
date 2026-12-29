"""Version d'affichage des photos : WebP, 1 600 px au plus, orientée. L'original est gardé tel quel (archive)."""

from pathlib import Path

from PIL import Image, ImageOps

# Assez pour un écran de téléphone plein, bien plus léger qu'une photo d'appareil.
DISPLAY_MAX_SIDE = 1600
# Qualité à laquelle la compression ne se voit pas sur un écran.
DISPLAY_QUALITY = 82


# Au-delà de 50 Mpx, Pillow prévient ; au-delà du double (100 Mpx), il refuse d'ouvrir l'image : une image piégée
# (petit fichier, très grande taille) ne remplit plus la mémoire du serveur. Une photo de téléphone en fait 48 au plus.
Image.MAX_IMAGE_PIXELS = 50_000_000

# Photo de profil : carrée, assez nette pour un grand rond, légère dans les listes.
AVATAR_SIDE = 400


def make_avatar_webp(source: Path, destination: Path) -> None:
    """Photo de profil : remise dans le bon sens, recadrée en carré au centre, 400 px de côté."""
    with Image.open(source) as original:
        # Réduite d'abord (une JPEG se décode alors à petite taille), puis remise dans le bon sens.
        original.thumbnail((AVATAR_SIDE * 3, AVATAR_SIDE * 3))
        upright = ImageOps.exif_transpose(original).convert("RGB")
        square = ImageOps.fit(upright, (AVATAR_SIDE, AVATAR_SIDE), Image.Resampling.LANCZOS)
        square.save(destination, "WEBP", quality=85, method=4)


def make_display_webp(source: Path, destination: Path) -> tuple[int, int]:
    """Écrit la version d'affichage et rend la taille de l'image une fois remise dans le bon sens."""
    with Image.open(source) as original:
        # La taille de l'original une fois remis dans le bon sens (orientations 5 à 8 : téléphone tourné).
        width, height = original.size
        if original.getexif().get(0x0112, 1) in (5, 6, 7, 8):
            width, height = height, width
        # Réduite avant d'être tournée et convertie : une JPEG se décode alors à petite taille, sans tout charger.
        original.thumbnail((DISPLAY_MAX_SIDE, DISPLAY_MAX_SIDE), Image.Resampling.LANCZOS)
        upright = ImageOps.exif_transpose(original)
        image = upright.convert("RGBA" if upright.mode in ("RGBA", "LA", "P") else "RGB")
        image.save(destination, "WEBP", quality=DISPLAY_QUALITY, method=4)
    return width, height
