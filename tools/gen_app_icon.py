#!/usr/bin/env python3
"""Génère l'icône d'app (iOS et Android) : lion Aube centré sur fond blanc.

Entrée  : design/logo/png/lion_aube.png (produit par tools/vectorize_logo.py)
Sorties : ios/App/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png
          android/app/src/main/res/mipmap-*/ic_launcher.png
Usage   : python3 tools/gen_app_icon.py
"""
import json
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
LION = ROOT / "design/logo/png/lion_aube.png"
BACKGROUND = (255, 255, 255)       # blanc (choix du 24 nov. 2026 ; avant : encre 10, 10, 11)
LION_RATIO = 0.68                  # part de l'icône occupée par le lion
ANDROID = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def icon(size: int) -> Image.Image:
    base = Image.new("RGB", (size, size), BACKGROUND)
    lion = Image.open(LION).convert("RGBA")
    side = int(size * LION_RATIO)
    lion = lion.resize((side, side), Image.LANCZOS)
    off = (size - side) // 2
    base.paste(lion, (off, off), lion)
    return base


def main() -> None:
    ios = ROOT / "ios/App/Assets.xcassets"
    appicon = ios / "AppIcon.appiconset"
    appicon.mkdir(parents=True, exist_ok=True)
    icon(1024).save(appicon / "AppIcon-1024.png")
    (ios / "Contents.json").write_text(json.dumps({"info": {"author": "xcode", "version": 1}}, indent=2) + "\n")
    (appicon / "Contents.json").write_text(json.dumps({
        "images": [{"filename": "AppIcon-1024.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}],
        "info": {"author": "xcode", "version": 1},
    }, indent=2) + "\n")
    for density, px in ANDROID.items():
        d = ROOT / f"android/app/src/main/res/mipmap-{density}"
        d.mkdir(parents=True, exist_ok=True)
        icon(px).save(d / "ic_launcher.png")
    print("icônes écrites (iOS 1024 px, Android 5 densités)")


if __name__ == "__main__":
    main()
