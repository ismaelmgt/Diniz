#!/usr/bin/env python3
"""Génère les tokens Swift et Kotlin depuis design/tokens.json.

Chaque couleur a une valeur claire et une valeur sombre : les apps suivent le réglage du téléphone.

Usage : python3 tools/gen_tokens.py [--check]
  --check : échoue si les fichiers générés ne sont pas à jour (utilisé par la CI).
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "design" / "tokens.json"
SWIFT_OUT = ROOT / "ios/Packages/DinizUIKit/Sources/DinizUIKit/Tokens/DinizTokens.swift"
KOTLIN_OUT = ROOT / "android/core/designsystem/src/main/kotlin/app/diniz/core/designsystem/theme/DinizTokens.kt"
HEADER = "Fichier généré par tools/gen_tokens.py depuis design/tokens.json — ne pas modifier."


def hex6(value: str) -> str:
    v = value.lstrip("#").upper()
    if len(v) != 6 or any(c not in "0123456789ABCDEF" for c in v):
        raise ValueError(f"Couleur invalide : {value}")
    return v


def swift(t: dict) -> str:
    out = [f"// {HEADER}", "", "import SwiftUI", "import UIKit", "", "public enum DinizPalette {"]
    for name, c in t["color"].items():
        if "comment" in c:
            out.append(f"    /// {c['comment']}")
        out.append(f"    public static let {name} = Color(dinizLight: 0x{hex6(c['light'])}, dark: 0x{hex6(c['dark'])})")
    out += ["}", "", "public enum DinizGradient {"]
    for name, g in t["gradient"].items():
        if "comment" in g:
            out.append(f"    /// {g['comment']}")
        stops = ", ".join(f"Color(dinizHex: 0x{hex6(s)})" for s in g["stops"])
        out.append(f"    public static let {name}: [Color] = [{stops}]")
    out += ["}", "", "public enum DinizFontFamily {"]
    for name, f in t["font"].items():
        if "comment" in f:
            out.append(f"    /// {f['comment']}")
        out.append(f'    public static let {name} = "{f["family"]}"')
    out += ["}", ""]
    for enum, key in (("DinizSpacing", "spacing"), ("DinizRadius", "radius"), ("DinizFontSize", "fontSize")):
        out.append(f"public enum {enum} {{")
        out += [f"    public static let {n}: CGFloat = {v}" for n, v in t[key].items()]
        out += ["}", ""]
    out += [
        "extension Color {",
        "    init(dinizHex hex: UInt32) {",
        "        self.init(uiColor: UIColor(dinizHex: hex))",
        "    }",
        "",
        "    init(dinizLight light: UInt32, dark: UInt32) {",
        "        self.init(uiColor: UIColor { traits in",
        "            UIColor(dinizHex: traits.userInterfaceStyle == .dark ? dark : light)",
        "        })",
        "    }",
        "}",
        "",
        "extension UIColor {",
        "    convenience init(dinizHex hex: UInt32) {",
        "        self.init(",
        "            red: CGFloat((hex >> 16) & 0xFF) / 255,",
        "            green: CGFloat((hex >> 8) & 0xFF) / 255,",
        "            blue: CGFloat(hex & 0xFF) / 255,",
        "            alpha: 1",
        "        )",
        "    }",
        "}",
        "",
    ]
    return "\n".join(out)


def kotlin(t: dict) -> str:
    names = list(t["color"])
    out = [f"// {HEADER}", "", "package app.diniz.core.designsystem.theme", "",
           "import androidx.compose.runtime.Immutable", "import androidx.compose.ui.graphics.Color",
           "import androidx.compose.ui.unit.dp", "import androidx.compose.ui.unit.sp", "",
           "@Immutable", "data class DinizColors("]
    out += [f"    val {n}: Color," for n in names]
    out += [")", ""]
    for theme in ("light", "dark"):
        out.append(f"val Diniz{theme.capitalize()}Colors = DinizColors(")
        out += [f"    {n} = Color(0xFF{hex6(t['color'][n][theme])})," for n in names]
        out += [")", ""]
    out.append("object DinizGradient {")
    for name, g in t["gradient"].items():
        if "comment" in g:
            out.append(f"    /** {g['comment']} */")
        out.append(f"    val {name} = listOf(" + ", ".join(f"Color(0xFF{hex6(s)})" for s in g["stops"]) + ")")
    out += ["}", "", "object DinizFontFamilyName {"]
    out += [f'    const val {n} = "{f["family"]}"' for n, f in t["font"].items()]
    out += ["}", ""]
    for obj, key, unit in (("DinizSpacing", "spacing", "dp"), ("DinizRadius", "radius", "dp"),
                           ("DinizFontSize", "fontSize", "sp")):
        out.append(f"object {obj} {{")
        out += [f"    val {n} = {v}.{unit}" for n, v in t[key].items()]
        out += ["}", ""]
    return "\n".join(out)


def main() -> int:
    tokens = json.loads(SRC.read_text(encoding="utf-8"))
    for name, c in tokens["color"].items():
        if "light" not in c or "dark" not in c:
            raise ValueError(f"La couleur {name} doit avoir une valeur light et dark")
    outputs = {SWIFT_OUT: swift(tokens), KOTLIN_OUT: kotlin(tokens)}
    check = "--check" in sys.argv
    stale = []
    for path, content in outputs.items():
        if check:
            if not path.exists() or path.read_text(encoding="utf-8") != content:
                stale.append(path.relative_to(ROOT))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding="utf-8")
            print(f"écrit : {path.relative_to(ROOT)}")
    if stale:
        print("Tokens non à jour, lancer python3 tools/gen_tokens.py :", *stale, sep="\n  ")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
