"""Validate the shared merchant rig and all three 256px atlases."""
import json
import math
from pathlib import Path

from PIL import Image

assets = Path(__file__).resolve().parents[1] / "src/main/resources/assets/witchersbestiary"
geo = json.loads((assets / "geo/arcane_merchant.geo.json").read_bytes())["minecraft:geometry"][0]
bones = {bone["name"]: bone for bone in geo["bones"]}
assert len(bones) == len(geo["bones"])
assert {"lid_left", "lid_right", "foot_left", "foot_right"} <= bones.keys()
for outfit in ("", "_herbalist", "_relic"):
    with Image.open(assets / f"textures/entity/arcane_merchant{outfit}.png") as atlas:
        assert atlas.size == (256, 256)

count = 0
for bone in bones.values():
    assert bone.get("parent", "root") in bones
    for cube in bone.get("cubes", []):
        assert all(n > 0 for n in cube["size"])
        assert all(math.isfinite(n) for n in cube["origin"] + cube["size"])
        for face in cube["uv"].values():
            u, v = face["uv"]
            w, h = face["uv_size"]
            assert 0 <= u < u+w <= 256 and 0 <= v < v+h <= 256
        count += 1

clips = json.loads((assets / "animations/arcane_merchant.animation.json").read_bytes())["animations"]
assert set(clips) == {f"animation.merchant.{name}" for name in ("idle", "walk", "greet")}
for clip in clips.values():
    assert clip["animation_length"] > 0 and clip["bones"].keys() <= bones.keys()
walk = clips["animation.merchant.walk"]["bones"]
assert all(len(walk[f"{joint}_{side}"]["rotation"]) >= 20 for joint in ("leg", "boot", "foot") for side in ("left","right"))
print(f"Arcane Merchant: {count} volumes, valid per-face UVs, three atlases and articulated lower legs")
