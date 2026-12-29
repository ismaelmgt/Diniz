"""Le service d'examen : il charge ses deux modèles depuis le disque, rend trois scores par image, refuse de lire hors
des dossiers permis, et sa version change avec ses poids."""

from __future__ import annotations

import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from diniz_screen.detectors import Screener  # noqa: E402
from diniz_screen.serve import allowed, handle  # noqa: E402

MODELS = Path(__file__).resolve().parents[1] / "models"
_SCREENER: list = []


def _screener() -> Screener:
    if not _SCREENER:
        _SCREENER.append(Screener(MODELS, "cpu"))
    return _SCREENER[0]


def test_three_scores_between_zero_and_one(tmp_path: Path) -> None:
    images = []
    for i, color in enumerate([(200, 220, 240), (40, 120, 60), (240, 240, 240)]):
        path = tmp_path / f"{i}.jpg"
        image = Image.new("RGB", (320, 240), color)
        ImageDraw.Draw(image).ellipse((80, 40, 240, 200), outline=(0, 0, 0), width=6)
        image.save(path)
        images.append(str(path))
    out = handle(_screener(), [tmp_path.resolve()], {"images": images})
    assert out["tool"] == "diniz-screen" and out["version"].startswith("nsfw-")
    for result in out["results"]:
        assert set(result["scores"]) == {"sexual", "nudity", "violence"}
        assert all(0.0 <= v <= 1.0 for v in result["scores"].values())


def test_reads_nothing_outside_the_allowed_folders(tmp_path: Path) -> None:
    other = Path(tempfile.mkdtemp())
    assert allowed(tmp_path / "a.jpg", [tmp_path.resolve()])
    assert not allowed(other / "a.jpg", [tmp_path.resolve()])
    assert not allowed(tmp_path / ".." / "x.jpg", [tmp_path.resolve()])
    try:
        handle(_screener(), [tmp_path.resolve()], {"images": [str(other / "a.jpg")]})
    except PermissionError:
        pass
    else:
        raise AssertionError("un fichier hors des dossiers permis a été lu")


def test_unreadable_file_scores_nothing(tmp_path: Path) -> None:
    broken = tmp_path / "casse.jpg"
    broken.write_bytes(b"pas une image")
    out = handle(_screener(), [tmp_path.resolve()], {"images": [str(broken)]})
    assert out["results"][0]["scores"] == {"sexual": 0.0, "nudity": 0.0, "violence": 0.0}


def _timm_forward(sd: dict, x: "torch.Tensor") -> "torch.Tensor":
    """Le ViT de timm, refait à la main : la référence de la conversion."""
    import torch
    import torch.nn.functional as F

    t = F.conv2d(x, sd["patch_embed.proj.weight"], sd["patch_embed.proj.bias"], stride=16).flatten(2).transpose(1, 2)
    t = torch.cat([sd["cls_token"].expand(x.shape[0], -1, -1), t], 1) + sd["pos_embed"]
    for i in range(12):
        b = f"blocks.{i}."
        y = F.layer_norm(t, (768,), sd[b + "norm1.weight"], sd[b + "norm1.bias"], 1e-6)
        qkv = F.linear(y, sd[b + "attn.qkv.weight"], sd[b + "attn.qkv.bias"]).reshape(x.shape[0], -1, 3, 12, 64)
        q, k, v = qkv.permute(2, 0, 3, 1, 4)
        y = ((q @ k.transpose(-2, -1)) * 64**-0.5).softmax(-1) @ v
        t = t + F.linear(y.transpose(1, 2).reshape(x.shape[0], -1, 768), sd[b + "attn.proj.weight"], sd[b + "attn.proj.bias"])
        y = F.layer_norm(t, (768,), sd[b + "norm2.weight"], sd[b + "norm2.bias"], 1e-6)
        y = F.linear(F.gelu(F.linear(y, sd[b + "mlp.fc1.weight"], sd[b + "mlp.fc1.bias"])), sd[b + "mlp.fc2.weight"], sd[b + "mlp.fc2.bias"])
        t = t + y
    t = F.layer_norm(t, (768,), sd["norm.weight"], sd["norm.bias"], 1e-6)
    return F.linear(t[:, 0], sd["head.weight"], sd["head.bias"])


def test_the_violence_weights_are_all_used() -> None:
    import torch
    from safetensors.torch import load_file

    sd = load_file(str(MODELS / "violence" / "model.safetensors"))
    x = torch.randn(2, 3, 224, 224)
    with torch.no_grad():
        ours = _screener().violence.model(pixel_values=x).logits
        reference = _timm_forward(sd, x)
    assert torch.allclose(ours, reference, atol=1e-3), (ours, reference)


def test_a_black_frame_is_not_judged(tmp_path: Path) -> None:
    black = tmp_path / "noir.jpg"
    Image.new("RGB", (320, 240), (5, 5, 5)).save(black)
    out = handle(_screener(), [tmp_path.resolve()], {"images": [str(black)]})
    assert out["results"][0]["scores"] == {"sexual": 0.0, "nudity": 0.0, "violence": 0.0}
