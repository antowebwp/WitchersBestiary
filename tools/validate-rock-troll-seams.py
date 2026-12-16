"""Check the troll rig, UV allocation, mounted pocket and contact keyframes."""
import base64
from itertools import product
import json
import math
from pathlib import Path
import re

from PIL import Image

repo = Path(__file__).resolve().parents[1]
root = repo / 'src/main/resources/assets/witchersbestiary'
rig = json.loads((root / 'geo/rock_troll.geo.json').read_bytes())['minecraft:geometry'][0]
bones = {bone['name']: bone for bone in rig['bones']}
clips = json.loads((root / 'animations/rock_troll.animation.json').read_bytes())['animations']
project = json.loads((repo / 'art_source/rock_troll/rock_troll.bbmodel').read_bytes())
atlas = root / 'textures/entity/rock_troll.png'
names = ('idle walk run attack_1 attack_2 heavy_slam hurt stagger death look_talk mount_idle '
         'mount_walk mount_attack rock_prepare rock_throw rock_recover').split()
assert all('animation.fighter.' + name in clips for name in names)
assert set(animation['name'] for animation in project['animations']) == set(clips)
for name, clip in clips.items():
    assert set(clip['bones']) <= bones.keys()
    for channels in clip['bones'].values():
        for keyframes in channels.values():
            if isinstance(keyframes, dict):
                assert all(0 <= float(t) <= clip['animation_length'] + .00001 for t in keyframes), name


def transform(point, pivot, angles):
    p = [a - b for a, b in zip(point, pivot)]
    for i, angle in enumerate(angles):
        a, b = (i + 1) % 3, (i + 2) % 3
        t = math.radians(angle)
        p[a], p[b] = p[a] * math.cos(t) - p[b] * math.sin(t), p[a] * math.sin(t) + p[b] * math.cos(t)
    return [a + b for a, b in zip(pivot, p)]


def model_space(point):
    x, y, z = point
    return [-x, y, z]


def angles(rotation):
    x, y, z = rotation
    return [-x, -y, z]


seen = set()
used = set()
padded = set()
count = 0
vertices = []
for bone in rig['bones']:
    name = bone['name']
    assert bone.get('parent', 'root') in seen or name == 'root'
    assert name not in seen
    seen.add(name)
    for cube in bone['cubes']:
        count += 1
        assert min(cube['size']) > 0 and len(cube['uv']) == 6
        if name != 'held_rock':
            for corner in product(*[(o, o+s) for o, s in zip(cube['origin'], cube['size'])]):
                vertices.append(transform(model_space(corner), model_space(cube.get('pivot', bone['pivot'])),
                                          angles(cube.get('rotation', [0, 0, 0]))))
        for mapping in cube['uv'].values():
            u, v = mapping['uv']
            w, h = mapping['uv_size']
            x0, x1 = sorted((u, u+w))
            y0, y1 = sorted((v, v+h))
            assert 0 < x0 < x1 < 512 and 0 < y0 < y1 < 512
            patch = set(product(range(x0, x1), range(y0, y1)))
            assert not used.intersection(patch)
            used.update(patch)
            reserved = set(product(range(x0 - 2, x1 + 2), range(y0 - 2, y1 + 2)))
            assert x0 >= 2 and y0 >= 2 and x1 <= 510 and y1 <= 510
            assert not padded.intersection(reserved)
            padded.update(reserved)

assert Image.open(atlas).size == (512, 512)
assert json.loads(atlas.with_suffix(".png.mcmeta").read_bytes())['texture']['blur'] is False
print(f'Atlas: {len(used)} mapped texels, {len(padded)} including edge padding, {count * 6} UV islands')
assert base64.b64decode(project['textures'][0]['source'].split(',')[1]) == atlas.read_bytes()
assert len(project['elements']) == count
assert len({element['uuid'] for element in project['elements']}) == count
assert bones['held_rock']['parent'] == 'right_fist'
for side in ('left', 'right'):
    assert bones[f'{side}_foot']['parent'] == f'{side}_shin'
    assert bones[f'{side}_fist']['parent'] == f'{side}_forearm'

height = max(y for _, y, _ in vertices) / 16
width = (max(x for x, _, _ in vertices) - min(x for x, _, _ in vertices)) / 16
assert 4.5 <= height <= 5.1 and width > height
seat = bones['chest']['cubes'][2]
assert not seat.get('rotation') and seat['size'][0] >= 10
seat_y = (seat['origin'][1] + seat['size'][1]) / 16
assert abs(seat_y - 3.40) < .02 and height - seat_y > 1.1

java = (repo / 'src/main/java/com/witchersbestiary/fist/TrollMountedCombat.java').read_text()
for constant, start, clip, key, initial in (
    ('PUNCH_HAND', 'right_fist', 'mount_attack', '0.4', [-29.8, 8, -11]),
    ('THROW_HAND', 'right_fist', 'rock_throw', '0.3', bones['held_rock']['pivot']),
):
    point = model_space(initial)
    animation = clips['animation.fighter.' + clip]['bones']
    current = start
    while current:
        bone = bones[current]
        rotation = animation.get(current, {}).get('rotation', {}).get(key, [0, 0, 0])
        point = transform(point, model_space(bone['pivot']), angles(rotation))
        current = bone.get('parent')
    expected = [v / 16 for v in (point[0], point[1], -point[2])]
    match = re.search(constant + r' = new Vec3d\(([^)]+)\)', java)
    assert match and math.dist(expected, list(map(float, match[1].split(',')))) < .001
    print(f'{constant} at tick {round(float(key) * 20)}: {expected}')
print(f'Validated {count} solids, {len(bones)} bones, {len(clips)} clips; rest bounds {width:.2f} x {height:.2f} blocks')
