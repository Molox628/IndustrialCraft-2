"""Disabled outputs, independent namespace filters and machine conservation across /reload."""
import time
import json
from zipfile import ZipFile
from equipment_test import require


def configure(home):
    config=home / "config/IC2.ini"
    config.parent.mkdir(exist_ok=True)
    overrides = config.parent / "ic2"
    overrides.mkdir(exist_ok=True)
    (overrides / "extractor.ini").write_text("minecraft:paper*2 = minecraft:feather*3\n",encoding="utf-8")
    (overrides / "uu_recipes.ini").write_text(
        '"U  |   |   " U:ic2:misc_resource#matter = missing:widget\n'
        '" U |   |   " U:ic2:misc_resource#matter = minecraft:air\n'
        '"  U|   |   " U:ic2:misc_resource#matter = minecraft:diamond_sword*2\n'
        '"   | U |   " U:ic2:misc_resource#matter = minecraft:stone\n', encoding="utf-8")
    (overrides / "furnace.ini").write_text("minecraft:flint = minecraft:brick @xp:0.125\n",encoding="utf-8")
    with config.open("a", encoding="utf-8") as stream:
        stream.write("""
[balance]
disableEnderChest=true
[recipes]
requireIc2Circuits=true
smeltToIc2Items=true
allowCoinCrafting=false
disable=minecraft:bucket,IC2:te@47,ic2:slag,minecraft:stone
purge=minecraft:tnt,minecraft:iron_ingot,ic2:generator
""")


def addon(home):
    # Stand-ins from another data pack. Never put these test ingredients in IC2 itself.
    with ZipFile(home / "mods/ic2-cell-probe.jar","a") as jar:
        for kind,id in (("basic","paper"),("advanced","feather")):
            jar.writestr(f"data/c/tags/item/circuits/{kind}.json",
                         json.dumps({"values":["minecraft:"+id]}))
        # A foreign result sharing a precise material tag and a control sharing only a family.
        jar.writestr("data/c/tags/item/ingots/tin.json",json.dumps({"values":["minecraft:brick"]}))
        jar.writestr("data/c/tags/item/ingots.json",json.dumps({"values":["ic2:tin_ingot","minecraft:iron_ingot"]}))
        for name,ingredient in (("multi","amethyst_shard"),("marked","prismarine_shard")):
            result={"id":"minecraft:brick","count":3}
            if name=="marked": result["components"]={"minecraft:custom_data":{"marker":1}}
            jar.writestr(f"data/ic2test/recipe/{name}.json",json.dumps({
                "type":"minecraft:smelting","ingredient":"minecraft:"+ingredient,
                "group":"ic2test","experience":0.625,"cookingtime":73,"result":result}))


def furnaces(game, enabled):
    xp="0.5" if enabled else "0.30000001192092896"
    product="ic2:tin_ingot" if enabled else "minecraft:brick"
    game.batch("setblock 8 148 3 air",
               "setblock 8 148 3 ic2:electric_furnace{ic2Energy:300}",
               "item replace block 8 148 3 container.0 with minecraft:amethyst_shard",
               "setblock 3 148 3 air","setblock 6 148 3 air",
               "setblock 3 148 3 furnace",
               "item replace block 3 148 3 container.0 with minecraft:clay_ball",
               "item replace block 3 148 3 container.1 with minecraft:coal",
               "setblock 6 148 3 ic2:electric_furnace{ic2Energy:300}",
               "item replace block 6 148 3 container.0 with minecraft:clay_ball")
    game.sprint(210)
    require(game,"IC2_SMELT_RESULT","data get block 3 148 3","data get block 6 148 3",
            "execute unless items block 3 148 3 container.0 *"
            " unless items block 6 148 3 container.0 *"
            f" if items block 3 148 3 container.2 {product}[count=1]"
            f" if items block 6 148 3 container.1 {product}[count=1]"
            f" if block 6 148 3 ic2:electric_furnace{{ic2Energy:0,ic2Xp:{xp}d}}"
            " unless items block 8 148 3 container.0 *"
            f" if items block 8 148 3 container.1 {product}[count=3]"
            " if block 8 148 3 ic2:electric_furnace{ic2Energy:0,ic2Xp:1.875d}"
            " run say IC2_SMELT_RESULT")


def circuits(game, strict=False):
    for trial in range(2):
        if trial: game.send("reload")
        for _ in range(160):
            output=game.batch("ic2_test_circuits_"+str(strict).lower())
            if "IC2_CIRCUITS_FAIL" in output:
                raise RuntimeError(output)
            if "IC2_CIRCUITS_PASS" in output: break
            time.sleep(.1)
        else: raise RuntimeError("Circuit tags failed to load")
        furnaces(game,strict)
    print("PASS circuit compatibility and reload strict="+str(strict), flush=True)
    print("PASS vanilla and electric furnace, count, time, XP, tagged results and reload smeltToIc2Items="+str(strict), flush=True)


def verify(game):
    circuits(game,True)
    for slot in range(3):
        pos = f"{8+slot} 145 3"
        game.batch(f"setblock {pos} ic2:uu_assembly_bench{{eu:80,pattern:{1<<slot},stencil:1b}}",
                   f"item replace block {pos} container.{slot} with ic2:matter")
    game.batch('setblock 3 145 3 ic2:metal_former{ic2Mode:2,ic2Energy:2000}',
               'item replace block 3 145 3 container.0 with ic2:iron_casing',
               'setblock 6 145 3 ic2:uu_assembly_bench{eu:80,pattern:16,stencil:1b}',
               'item replace block 6 145 3 container.10 with ic2:matter')
    for trial in range(2):
        if trial:
            game.send("reload")
        for _ in range(160):
            output=game.batch("ic2_test_recipe_settings")
            if "IC2_RECIPE_POLICY_FAIL" in output:
                raise RuntimeError(output)
            if "IC2_RECIPE_POLICY_PASS" in output:
                break
            time.sleep(.1)
        else:
            raise RuntimeError("Recipe manager did not pass on reload")
        game.sprint(220)
        for slot in range(3):
            pos = f"{8+slot} 145 3"
            marker = f"IC2_INVALID_UU_{slot}"
            require(game,marker,f"data get block {pos}",
                    f"execute if block {pos} ic2:uu_assembly_bench{{eu:80,progress:0}}"
                    f" if items block {pos} container.{slot} ic2:matter[count=1]"
                    f" unless items block {pos} container.13 * run say {marker}")
        require(game,"IC2_DISABLED_SAFE","data get block 3 145 3","data get block 6 145 3",
                "execute if block 3 145 3 ic2:metal_former{ic2Mode:2,ic2Energy:2000,ic2Progress:0}"
                " if items block 3 145 3 container.0 ic2:iron_casing"
                " unless items block 3 145 3 container.* ic2:coin"
                " if block 6 145 3 ic2:uu_assembly_bench{eu:80,progress:0}"
                " if items block 6 145 3 container.10 ic2:matter"
                " unless items block 6 145 3 container.* minecraft:stone run say IC2_DISABLED_SAFE")
    print("PASS recipe settings, tin vs iron buckets, coin press, machine byproduct, solid UU and reload",flush=True)
