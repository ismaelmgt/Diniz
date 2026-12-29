#!/usr/bin/env bash
# Archive DINIZ pour l'App Store, sans les directs (LiveKit) tant que la démarche réglementaire n'est pas terminée.
#
# LiveFeature (LiveKit, donc WebRTC : un chiffrement non exempté) est relié à la cible DINIZ dans toutes les
# configurations, pour que la version de développement ait les directs. Une archive faite telle quelle embarquerait
# WebRTC même éteint. Ce script retire LiveFeature de la cible le temps de l'archive, remet le projet exactement comme
# avant, puis vérifie qu'aucun framework LiveKit ou WebRTC n'est dans l'app : sinon il refuse.
#
#   bash tools/archiver-app-store.sh          → ios/build/DINIZ.xcarchive (puis l'envoyer depuis Xcode › Organizer)
#   bash tools/archiver-app-store.sh --essai  → seulement vérifier, avec une compilation Release pour le simulateur
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PROJECT="$ROOT/ios/DINIZ.xcodeproj/project.pbxproj"
BACKUP="$(mktemp -t diniz-pbxproj)"
cp "$PROJECT" "$BACKUP"
trap 'cp "$BACKUP" "$PROJECT"; rm -f "$BACKUP"; echo "▸ Projet remis comme avant."' EXIT

echo "▸ LiveFeature retiré de la cible, le temps de l'archive"
python3 - "$PROJECT" <<'PY'
import re
import sys

path = sys.argv[1]
text = open(path, encoding="utf-8").read()
ids = set(re.findall(r"^\s*([0-9A-F]{24}) /\* LiveFeature in Frameworks \*/ = \{", text, re.M))
products = set(re.findall(r"^\s*([0-9A-F]{24}) /\* LiveFeature \*/ = \{", text, re.M))
if not ids and not products:
    print("  (LiveFeature n'était pas relié)")
    sys.exit(0)
lines = []
for line in text.split("\n"):
    stripped = line.strip()
    # La ligne du fichier relié, son entrée dans « Frameworks », et le produit dans la liste de la cible.
    if any(stripped.startswith(f"{i} /* LiveFeature in Frameworks */") for i in ids):
        continue
    if any(stripped == f"{p} /* LiveFeature */," for p in products):
        continue
    lines.append(line)
open(path, "w", encoding="utf-8").write("\n".join(lines))
print(f"  {len(ids)} lien(s) et {len(products)} produit(s) retirés")
PY

# Chaque réglage de compilation nommé « Release » est lu en entier : DINIZ_LIVE ne doit y être nulle part.
if ! python3 - "$PROJECT" <<'PY'
import re
import sys

text = open(sys.argv[1], encoding="utf-8").read()
blocks = re.findall(r"isa = XCBuildConfiguration;(.*?)\n\s*name = (\S+);", text, re.S)
releases = [body for body, name in blocks if name.strip('"') == "Release"]
if not releases:
    print("  aucun réglage Release trouvé", file=sys.stderr)
    sys.exit(1)
sys.exit(1 if any("DINIZ_LIVE" in body for body in releases) else 0)
PY
then
  echo "✗ DINIZ_LIVE est allumé en Release (ou le projet est illisible) : les directs ne doivent pas partir sur l'App Store." >&2
  exit 1
fi

cd "$ROOT/ios"
if [[ "${1:-}" == "--essai" ]]; then
  OUT="$(mktemp -d -t diniz-essai)"
  echo "▸ Compilation Release (simulateur) pour vérifier"
  xcodebuild -project DINIZ.xcodeproj -scheme DINIZ -configuration Release \
    -destination 'generic/platform=iOS Simulator' -derivedDataPath "$OUT" build CODE_SIGNING_ALLOWED=NO -quiet
  APP="$(ls -d "$OUT"/Build/Products/Release-iphonesimulator/*.app | head -1)"
else
  ARCHIVE="$ROOT/ios/build/DINIZ.xcarchive"
  rm -rf "$ARCHIVE"
  echo "▸ Archive Release pour l'App Store"
  xcodebuild -project DINIZ.xcodeproj -scheme DINIZ -configuration Release \
    -destination 'generic/platform=iOS' -archivePath "$ARCHIVE" archive -quiet
  APP="$(ls -d "$ARCHIVE"/Products/Applications/*.app | head -1)"
fi

echo "▸ Vérification : aucun LiveKit ni WebRTC dans l'app"
BINARY="$APP/$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$APP/Info.plist")"
if ls "$APP/Frameworks" 2>/dev/null | grep -iqE "webrtc|livekit" || otool -L "$BINARY" | grep -iqE "webrtc|livekit"; then
  echo "✗ L'app embarque encore LiveKit ou WebRTC : ne l'envoie pas à Apple." >&2
  ls "$APP/Frameworks" 2>/dev/null | grep -iE "webrtc|livekit" >&2 || true
  exit 1
fi
echo "✓ Ni LiveKit ni WebRTC dans $(basename "$APP")."
if [[ "${1:-}" != "--essai" ]]; then
  echo "  Archive prête : $ARCHIVE — à envoyer depuis Xcode › Window › Organizer."
fi
