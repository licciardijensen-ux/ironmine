"""Rebuild recipes.json from a clone of NotEnoughUpdates-REPO: python3 tools/make_recipes.py <repo>"""
import json, os, re, sys

repo = sys.argv[1]
out = os.path.join(os.path.dirname(__file__), "..", "src/client/resources/ironmine/recipes.json")

TARGETS = """MITHRIL_DRILL_1 MITHRIL_DRILL_2 GEMSTONE_DRILL_1 GEMSTONE_DRILL_2 GEMSTONE_DRILL_3 GEMSTONE_DRILL_4
TITANIUM_DRILL_1 TITANIUM_DRILL_2 TITANIUM_DRILL_3 TITANIUM_DRILL_4 DIVAN_DRILL
MITHRIL_DRILL_ENGINE TITANIUM_DRILL_ENGINE RUBY_POLISHED_DRILL_ENGINE SAPPHIRE_POLISHED_DRILL_ENGINE AMBER_POLISHED_DRILL_ENGINE
MITHRIL_FUEL_TANK TITANIUM_FUEL_TANK GEMSTONE_FUEL_TANK PERFECTLY_CUT_FUEL_TANK
GOBLIN_OMELETTE GOBLIN_OMELETTE_PESTO GOBLIN_OMELETTE_SPICY GOBLIN_OMELETTE_SUNNY_SIDE GOBLIN_OMELETTE_BLUE_CHEESE
TUNGSTEN_KEYCHAIN STARFALL_SEASONING DRILL_ENGINE FUEL_TANK GOLDEN_PLATE MITHRIL_PLATE
DIVAN_HELMET DIVAN_CHESTPLATE DIVAN_LEGGINGS DIVAN_BOOTS DWARVEN_HANDWARMERS DIVAN_PENDANT""".split()

def load(item):
    path = os.path.join(repo, "items", item.replace(":", "-") + ".json")
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as f:
        return json.load(f)

def add(inputs, spec):
    if spec:
        item, _, n = spec.rpartition(":")
        inputs[item] = inputs.get(item, 0) + int(float(n))

def recipe_of(item, data):
    all_recipes = list(data.get("recipes") or [])
    if data.get("recipe"):
        all_recipes.insert(0, dict(data["recipe"], type="crafting"))
    for r in all_recipes:
        # Raw resources also have "uncraft from block" recipes, so only expand
        # crafting recipes for enchanted items and the targets themselves.
        kind = r.get("type")
        if kind == "crafting" and not (item.startswith("ENCHANTED_") or item in TARGETS):
            continue
        if kind not in ("forge", "crafting"):
            continue
        inputs = {}
        if kind == "forge":
            for spec in r["inputs"]:
                add(inputs, spec)
        else:
            for slot in ("A1", "A2", "A3", "B1", "B2", "B3", "C1", "C2", "C3"):
                add(inputs, r.get(slot, ""))
        entry = {"count": int(r.get("count", 1)) or 1, "inputs": inputs}
        if kind == "forge":
            entry["seconds"] = int(r.get("duration", 0))
        return entry
    return None

items, todo = {}, list(TARGETS)
while todo:
    item = todo.pop()
    if item in items:
        continue
    data = load(item)
    if data is None:
        items[item] = {"name": item.replace("_", " ").title()}
        continue
    entry = {"name": re.sub("\u00a7.", "", data.get("displayname", item))}
    hotm = re.search(r"HotM (\d+)", data.get("crafttext", ""))
    if hotm:
        entry["hotm"] = int(hotm.group(1))
    recipe = recipe_of(item, data)
    if recipe:
        entry.update(recipe)
        todo.extend(recipe["inputs"])
    items[item] = entry

EXTRA_ICONS = """GOLD_SPADE GLACITE_CHESTPLATE TITANIUM_DRILL_1 SORROW_CHESTPLATE DIVAN_CHESTPLATE DWARVEN_HANDWARMERS
DIVAN_PENDANT MITHRIL_DRILL_1""".split()

def icon(item):
    data = load(item)
    if data is None:
        return None
    tag = data.get("nbttag", "")
    entry = {"item": data.get("itemid", "minecraft:paper"), "damage": int(data.get("damage", 0))}
    model = re.search(r'ItemModel:"([^"]+)"', tag)
    if model:
        entry["model"] = model.group(1)
    texture = re.search(r'Value:"([^"]+)"', tag)
    if texture:
        entry["texture"] = texture.group(1)
    return entry

icons = {i: icon(i) for i in sorted(set(items) | set(EXTRA_ICONS))}
icons = {i: v for i, v in icons.items() if v}

os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "w", encoding="utf-8") as f:
    json.dump({"targets": [t for t in TARGETS if "inputs" in items.get(t, {})], "items": items, "icons": icons}, f, indent=1, sort_keys=True)
print(len(items), "items;", "no recipe:", [t for t in TARGETS if "inputs" not in items.get(t, {})])
