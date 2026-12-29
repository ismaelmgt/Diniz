# Service de sens

Lit une œuvre (quelques images, ou à défaut son texte) et rend un vecteur normé. Le serveur DINIZ s'en sert pour
n'opposer en battle que des œuvres de même thème, et pour rapprocher dans « Pour toi » les œuvres qui se ressemblent.

- Modèle : `google/siglip2-base-patch16-224` (Apache 2.0, multilingue), sur le processeur.
- Sans état : ni image, ni texte, ni journal des requêtes ne sont gardés.
- Sur la même machine que le serveur, joint par `DINIZ_SENS_URL`. Sans lui, l'arène apparie par le niveau seul.

## Lancer

```
python -m diniz_sens.service --model <dossier du modèle SigLIP 2> --port 8102 --threads 4
```

Dépendances : `pyproject.toml` (torch, transformers, pillow). Sur le serveur,
envoie ce dossier dans `~/diniz-sens/app` et relance le service `diniz-sens-dev`.

## API

```
POST /v1/sens   {"images": [JPEG en base64…], "text": "titre et description"}
             →  {"model": "...", "vector": [...], "from": "images" | "text"}
GET  /v1/health
```
