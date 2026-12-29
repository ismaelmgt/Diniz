# screen — l'examen automatique des images

Service séparé, sur la machine du serveur (127.0.0.1 seulement). Avant qu'une œuvre paraisse, le serveur lui envoie
les chemins de ses images (et d'images tirées de ses vidéos) ; il rend trois scores par image : `sexual`, `nudity`,
`violence`, de 0 à 1. Le serveur décide (`backend/app/modules/screening/rules.py`) : pas mise en ligne, floutée
derrière un avertissement, ou publiée. Aucune image ne quitte la machine ; le service ne garde rien.

## Modèles (Apache 2.0, lus sur le disque)

| Dossier | Modèle | Ce qu'il voit |
|---|---|---|
| `models/nsfw` | [LukeJacob2023/nsfw-image-detector](https://huggingface.co/LukeJacob2023/nsfw-image-detector) (ViT, 343 Mo) | dessins, hentai, neutre, porno, suggestif |
| `models/violence` | [jaranohaal/vit-base-violence-detection](https://huggingface.co/jaranohaal/vit-base-violence-detection) (ViT, 343 Mo) | violent ou non |

`models/` reste hors de git. Écartés : NudeNet (modèles YOLOv8, licence AGPL) ; CLIP d'OpenAI (déploiement hors champ
selon sa fiche). Les empreintes contre la pédocriminalité (PhotoDNA, Thorn Safer, Arachnid Shield) viendront à part,
avec l'accord de leur organisme.

```bash
python3 -c "from huggingface_hub import snapshot_download as d; d('LukeJacob2023/nsfw-image-detector', local_dir='models/nsfw', allow_patterns=['*.json','model.safetensors','README.md']); d('jaranohaal/vit-base-violence-detection', local_dir='models/violence', allow_patterns=['*.json','model.safetensors','README.md'])"
```

## Lancer

```bash
python3 -m diniz_screen.serve --models models --allow ../backend/media --allow "$TMPDIR" --port 8200
```

Côté serveur : `DINIZ_SCREENING_URL=http://127.0.0.1:8200`. Sans réponse, rien ne paraît : les publications attendent.

## Essais

```bash
cd tests && python3 -m pytest -q
```
