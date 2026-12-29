# Polices DINIZ

| Police | Usage | Licence |
|---|---|---|
| Inter Tight (Regular, Medium, SemiBold, Bold) | Interface, chiffres, titres d'écran | SIL Open Font License 1.1 (`OFL-InterTight.txt`) |
| Instrument Serif Italic | Titres d'œuvres uniquement | SIL Open Font License 1.1 (`OFL-InstrumentSerif.txt`) |
| IBM Plex Mono Medium | Texte par-dessus « Machine » | SIL Open Font License 1.1 (`OFL-IBMPlexMono.txt`) |
| Anton Regular | Texte par-dessus « Affiche » | SIL Open Font License 1.1 (`OFL-Anton.txt`) |
| Caveat Bold | Texte par-dessus « Manuscrit » | SIL Open Font License 1.1 (`OFL-Caveat.txt`) |
| Playfair Display SemiBold | Texte par-dessus « Élégant » | SIL Open Font License 1.1 (`OFL-PlayfairDisplay.txt`) |
| Nunito ExtraBold | Texte par-dessus « Arrondi » | SIL Open Font License 1.1 (`OFL-Nunito.txt`) |

Source : Google Fonts. Copies embarquées :
- iOS : `ios/Packages/DinizUIKit/Sources/DinizUIKit/Resources/Fonts/` (enregistrées au lancement par `DinizFont.registerFonts()`)
- Android : `android/core/designsystem/src/main/res/font/`
- Serveur (incrustation des textes) : `backend/app/modules/media/fonts/`

Les cinq polices du texte par-dessus sont des instances fixes (une seule graisse) servies par Google Fonts, pour que
les apps et le serveur dessinent exactement la même lettre.
