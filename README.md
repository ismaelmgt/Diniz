# Diniz

**Le réseau social des artistes : on y montre ses créations, sans publicité, sans commentaires et sans course aux « j'aime ».**

Un serveur Python, une app iPhone et une app Android, conçus et développés par **Paul Maingault**.
L'app iPhone est sur l'App Store depuis novembre 2026. Ce dépôt correspond à la version 1.1.0, build 9.

`Python 3.12` · `FastAPI` · `SQLAlchemy` · `Swift 6 / SwiftUI` · `Kotlin / Jetpack Compose` · `OpenAPI`

| Le fil | L'arène | Les groupes |
|:---:|:---:|:---:|
| ![Le fil : une œuvre en plein écran](docs/captures/04-fil-route.jpg) | ![L'arène : deux œuvres face à face](docs/captures/07-arene.jpg) | ![Un groupe de discussion](docs/captures/10-groupe.jpg) |

<sub>Visuels de la fiche App Store. Photos : Pixabay. Les comptes montrés sont fictifs.</sub>

## Sommaire

1. [Le projet en bref](#1-le-projet-en-bref)
2. [Ce que fait l'application](#2-ce-que-fait-lapplication)
3. [Par où commencer la lecture du code](#3-par-où-commencer-la-lecture-du-code)
4. [Architecture](#4-architecture)
5. [Un module en détail : la modération](#5-un-module-en-détail--la-modération)
6. [Lancer le serveur](#6-lancer-le-serveur)
7. [Compiler les applications](#7-compiler-les-applications)
8. [Tests et contrôles](#8-tests-et-contrôles)
9. [Sécurité et données personnelles](#9-sécurité-et-données-personnelles)
10. [Limites connues](#10-limites-connues)
11. [Droits](#11-droits)

---

## 1. Le projet en bref

Sur Diniz, on publie une image, une vidéo ou un morceau. À la place des « j'aime », on donne de l'**aura** à une œuvre.
Le poids d'un don dépend de règles écrites et testées, qui limitent les échanges de complaisance et les attaques en
groupe.

| | |
|---|---|
| **Serveur** | 41 modules métier, 299 opérations d'API, 573 tests automatisés |
| **iPhone** | iOS 26, Swift 6, un package par couche et par fonctionnalité |
| **Android** | Android 8 et plus, un module Gradle par couche et par fonctionnalité |
| **Langues** | 23, dont l'arabe et l'hébreu (écriture de droite à gauche) |
| **Taille** | environ 61 000 lignes de Python, 56 000 de Swift et 52 000 de Kotlin |

## 2. Ce que fait l'application

Cinq onglets : **Général**, **Infinite**, **Battles**, **Messages** et **Profil**.

| Fonction | En pratique | Code du serveur |
|---|---|---|
| **Général** | Les œuvres en plein écran : « Pour toi », « Abonnements », « Récent » | [`feed`](backend/app/modules/feed) |
| **Aura** | Un don de points à une œuvre, pondéré par des règles anti-abus | [`aura`](backend/app/modules/aura) |
| **Infinite** | L'univers d'un seul artiste, œuvre après œuvre | [`echo`](backend/app/modules/echo) |
| **Battles et arène** | Deux œuvres face à face, sans les noms, avec 5 points à partager | [`battles`](backend/app/modules/battles) |
| **Création** | Brouillons, retouches, montage vidéo, pistes de son | [`drafts`](backend/app/modules/drafts), [`media`](backend/app/modules/media) |
| **Stories** | Une œuvre en train de naître, visible 24 heures | [`genesis`](backend/app/modules/genesis) |
| **Messages** | Conversations privées et demandes d'inconnus. Un message s'efface pour tous pendant 72 heures. | [`messages`](backend/app/modules/messages) |
| **Groupes animés** | Le créateur choisit qui écrit. Les autres lisent, demandent la parole et donnent leur aura aux messages. | [`messages`](backend/app/modules/messages) |
| **Recherche de copies** | Reconnaît un son ou une image, même recadré ou accéléré | [`fingerprints`](backend/app/modules/fingerprints) |
| **Modération** | Signalements, décisions motivées, recours | [`moderation`](backend/app/modules/moderation), [`reports`](backend/app/modules/reports) |
| **Compte** | Export de ses données, suppression, appareils connectés | [`account`](backend/app/modules/account), [`identity`](backend/app/modules/identity) |

**Dans le code, mais pas dans l'app actuelle.** Le build 9 a retiré de l'app les salons, les projets, l'atelier et l'espace
Collab. Leurs modules restent sur le serveur, avec leurs tests (`salons`, `projects`, `atelier`, `collab_access`, `licences`,
`calls`, `store`, `places`). Les appels audio et les vidéos en direct sont écrits, mais ne sont pas ouverts au public.

## 3. Par où commencer la lecture du code

| Pour voir… | Ouvrir |
|---|---|
| Des règles métier pures, sans base ni réseau | [`moderation/rules.py`](backend/app/modules/moderation/rules.py) |
| La logique d'un module complet | [`moderation/service.py`](backend/app/modules/moderation/service.py) |
| Des tests qui racontent le comportement attendu | [`tests/test_moderation.py`](backend/tests/test_moderation.py) |
| Les frontières entre modules, contrôlées par un outil | [`backend/pyproject.toml`](backend/pyproject.toml), sections `importlinter` |
| Le stockage des mots de passe | [`identity/passwords.py`](backend/app/modules/identity/passwords.py) |
| Le frein aux essais répétés | [`core/attempts.py`](backend/app/core/attempts.py) |
| Le contrat d'API | [`api/openapi.json`](api/openapi.json) |

## 4. Architecture

```mermaid
flowchart LR
  ios["App iPhone<br/>SwiftUI"]
  android["App Android<br/>Jetpack Compose"]
  modo["App de modération<br/>SwiftUI"]
  contrat[["Contrat OpenAPI<br/>api/openapi.json"]]
  api["Serveur<br/>FastAPI, 41 modules"]
  base[("Base de données<br/>SQLAlchemy + Alembic")]
  fichiers[("Images, sons, vidéos")]
  screen["screen/<br/>examen des images"]
  sens["sens/<br/>thème des œuvres"]

  ios --> api
  android --> api
  modo --> api
  api -. "génère" .-> contrat
  contrat -. "génère les clients" .-> ios
  contrat -. "génère les clients" .-> android
  api --> base
  api --> fichiers
  api --> screen
  api --> sens
```

### Un seul contrat pour toutes les apps

Le serveur est la source. Il exporte son contrat dans `api/openapi.json`, et le code réseau des deux apps est généré à partir
de ce fichier. Un script vérifie que le fichier versionné correspond toujours au serveur.

### Chaque module du serveur suit le même plan

```mermaid
flowchart LR
  A["api.py<br/>routes HTTP"] --> S["service.py<br/>logique métier"] --> R["repository.py<br/>accès à la base"] --> M["models.py<br/>tables"]
  S --> P["rules.py<br/>règles pures"]
```

- La route traduit la requête, puis appelle le service. Elle ne contient pas de logique métier.
- Un module passe par le **service** d'un autre, et non par ses tables.
- Les règles pures n'importent ni la base, ni le réseau, ni FastAPI. Elles se testent donc seules.

Ces principes sont écrits sous forme de 11 règles `import-linter`, avec leur périmètre, dans
[`pyproject.toml`](backend/pyproject.toml).

### Organisation du dépôt

```
api/        contrat OpenAPI exporté par le serveur
backend/    serveur Python
  app/core/       configuration, base, erreurs, langues, e-mails, notifications
  app/modules/    un dossier par domaine métier
  migrations/     évolutions de la base (Alembic)
  tests/          tests automatisés
ios/        app iPhone et app de modération
  Packages/       DinizDomain, DinizData, DinizNetwork, DinizUIKit, Features/
android/    app Android
  core/           domain, data, network, designsystem, calls
  feature/        feed, battles, messages, profile, echo, live, calls
design/     couleurs, tailles et polices, communes aux deux apps
screen/     service Python : examen automatique des images
sens/       service Python : rapproche les œuvres de même thème
tools/      scripts : contrat, design, traductions
docs/       captures d'écran
```

## 5. Un module en détail : la modération

Ce module applique des obligations du règlement européen sur les services numériques (DSA). La décision finale sur un
signalement revient à un humain, et elle doit être motivée.

```mermaid
flowchart LR
  A["Signalement"] --> B["File triée<br/>par gravité"] --> C["Décision motivée<br/>par un modérateur"]
  C --> D["L'auteur et les<br/>signaleurs sont prévenus"] --> E["Recours possible<br/>pendant 6 mois"]
  E --> F["Examen par<br/>un autre modérateur"]
```

| Règle | Où elle est écrite |
|---|---|
| Les dossiers les plus graves passent devant, puis ceux signalés par le plus de comptes vérifiés, puis les plus anciens. De faux comptes ne font rien remonter. | `priority_key` |
| Une décision sans motif est refusée. Sauf classement sans suite, elle doit citer la règle ou la loi appliquée. | `check_decision` |
| L'auteur a 183 jours pour contester. | `check_appeal` |
| Celui qui a décidé ne peut pas examiner le recours, et l'auteur non plus. | `check_settlement` |
| Le rapport de transparence donne des nombres, pas des noms. | `counts`, `median` |

Toutes ces fonctions sont dans [`moderation/rules.py`](backend/app/modules/moderation/rules.py).

## 6. Lancer le serveur

**Il faut** : [uv](https://docs.astral.sh/uv/), qui installe Python 3.12 et les dépendances. La base est un simple fichier
SQLite. Aucun compte ni aucune clé n'est nécessaire.

**1. Installer les dépendances**

```bash
cd backend
uv sync --python 3.12
```

**2. Démarrer**

```bash
DINIZ_OPEN_DOMAINS='["cinema","musique","photo"]' \
DINIZ_ACCOUNTS_VERIFIED_BY_DEFAULT=true \
DINIZ_DATABASE_URL='sqlite+aiosqlite:///./dev.db' \
uv run uvicorn app.main:create_app --factory --port 8000
```

**3. Essayer**

- Documentation interactive de l'API : <http://localhost:8000/docs>
- État du serveur : <http://localhost:8000/v1/health>

| Réglage | Rôle |
|---|---|
| `DINIZ_DATABASE_URL` | Adresse de la base |
| `DINIZ_OPEN_DOMAINS` | Domaines artistiques ouverts (vide : tous) |
| `DINIZ_ACCOUNTS_VERIFIED_BY_DEFAULT` | Comptes considérés comme vérifiés, pour les essais |
| `DINIZ_MEDIA_DIR` | Dossier des images, sons et vidéos |

Tous les réglages sont décrits dans [`core/config.py`](backend/app/core/config.py). Les services externes (e-mails,
notifications, examen des images) restent éteints tant que leurs clés sont vides.

## 7. Compiler les applications

### Android

Il faut un JDK 21 et le SDK Android 37 (variable `ANDROID_HOME`).

```bash
cd android
./gradlew :app:assembleDebug
```

### iPhone

Il faut Xcode avec le SDK iOS 26 ou plus récent. Ouvrir `ios/DINIZ.xcodeproj` et choisir le schéma `DINIZ`, ou :

```bash
cd ios
xcodebuild -project DINIZ.xcodeproj -scheme DINIZ -destination 'generic/platform=iOS Simulator' \
  -skipPackagePluginValidation CODE_SIGNING_ALLOWED=NO build
```

| Application | Compilation le 29 décembre 2026 |
|---|---|
| Android (version de développement) | ✅ réussie |
| iPhone (simulateur) | ✅ réussie |

L'adresse du serveur est à renseigner : `ios/Config/Info-Release.plist` et `android/core/network/build.gradle.kts` contiennent une
adresse d'exemple.

## 8. Tests et contrôles

```bash
cd backend
uv run pytest -q          # tests
uv run lint-imports       # frontières entre modules
uv run python ../tools/export_openapi.py --check   # contrat d'API à jour
```

Résultats obtenus le 29 décembre 2026, sur macOS :

| Contrôle | Résultat |
|---|---|
| Tests du serveur | ✅ 573 réussis |
| Frontières entre modules | ✅ 11 règles sur 11 |
| Contrat d'API à jour | ✅ |
| Types (`mypy` strict) | ⚠️ 95 erreurs, dont 79 dans les tests |
| Style (`ruff`) | ⚠️ 12 lignes trop longues, 5 fichiers à reformater |
| Fichiers de design générés | ⚠️ 2 couleurs ajoutées à la main, à reporter dans `design/tokens.json` |

Les tests utilisent une base en mémoire et n'appellent aucun service payant. Ils passent surtout par l'API, comme le ferait une app :
créer un compte, publier, signaler, décider, contester.

## 9. Sécurité et données personnelles

| Sujet | Choix |
|---|---|
| **Mots de passe** | Hachés avec scrypt et un sel aléatoire. Les anciens hachages sont refaits à la connexion. |
| **Connexion** | Seule l'empreinte du jeton est gardée en base. Une session inactive expire après 60 jours. |
| **Essais répétés** | 5 essais par quart d'heure pour un même appareil et un même identifiant, sans bloquer le vrai titulaire. |
| **Compte inconnu** | Même réponse que pour un mauvais mot de passe. |
| **Codes par e-mail** | Valables 15 minutes, annulés après 5 erreurs. |
| **Export** | Chacun peut télécharger ses données. |
| **Suppression** | Délai de 30 jours pour changer d'avis, puis effacement. |
| **Clés et secrets** | Lus dans l'environnement. Aucun n'est dans ce dépôt. |

## 10. Limites connues

- L'app Android n'est pas publiée sur Google Play.
- Trois contrôles ne sont pas encore au vert : types, style et fichiers de design (voir plus haut).
- L'intégration continue est écrite dans `.github/workflows/ci.yml`, mais elle n'a jamais tourné.
- Le frein aux essais répétés est gardé en mémoire : il est prévu pour un seul processus serveur.
- Quatre langues sont relues (français, anglais, espagnol, arabe). Les autres traductions restent à faire relire.
- L'app iPhone n'a pas de tests automatisés, et l'app Android en a 56. L'essentiel des tests porte sur le serveur.
- Le serveur garde des modules que l'app n'utilise plus depuis le build 9.

**Ce que cette copie ne contient pas** : les scripts et les adresses du serveur de production, les clés, et un service de
recommandation séparé. Le fil utilise ici une formule de classement simple. L'inscription d'empreintes dans un registre externe
est débranchée. L'historique git d'origine n'est pas repris : le dépôt commence par un état complet du projet.

## 11. Droits

© 2026 Paul Maingault. Tous droits réservés : le code peut être consulté, sa réutilisation demande mon accord.
Les polices sont sous licence SIL Open Font License (voir [`design/fonts/`](design/fonts)).
