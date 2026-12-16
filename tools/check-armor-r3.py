"""Check the inventory resources and wearable layers in a built R3 jar."""
import json
import sys
import zipfile
from struct import unpack

schools = "viper wolf manticore cat bear griffin".split()
tiers = ("", "enhanced_", "mastercrafted_")
assets = "assets/witchersbestiary/"
armor = assets + "textures/models/armor/"


def png(path):
    data = jar.read(path)
    assert data.startswith(b"\x89PNG\r\n\x1a\n"), path
    return unpack(">II", data[16:24])


with zipfile.ZipFile(sys.argv[1]) as jar:
    for school in schools:
        assert png(armor + school + "_details.png") == (64, 96)
        for tier in tiers:
            prefix = school + "_" + tier
            for layer in "12":
                assert png(armor + prefix + "armor_layer_" + layer + ".png") == (64, 32)
            for slot in ("helmet", "chestplate", "leggings", "boots"):
                item = prefix + slot
                png(assets + "textures/item/" + item + ".png")
                json.loads(jar.read(assets + "models/item/" + item + ".json"))
                recipe = json.loads(jar.read("data/witchersbestiary/recipe/" + item + ".json"))
                assert recipe["result"]["id"] == "witchersbestiary:" + item, item
    print("72 inventory models, icons and recipe outputs, 36 layers and 6 detail atlases OK")
