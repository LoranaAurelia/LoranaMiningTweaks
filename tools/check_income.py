"""Read-only independent check of an Alpha 4 /loranamt stats export snapshot."""
import argparse
import collections
import json
import math
import pathlib
import re
import urllib.request

GEMS = dict(RUBY=3, TOPAZ=5, AMBER=4, JADE=4, SAPPHIRE=4, AMETHYST=4,
            OPAL=4, JASPER=6, ONYX=6, PERIDOT=6, CITRINE=6, AQUAMARINE=6)
METALS = dict(MITHRIL=8, TITANIUM=20, GLACITE=12, UMBER=10, TUNGSTEN=10)
UNITS = dict(ROUGH=1, FLAWED=80, FINE=6400, FLAWLESS=512000)
PRODUCTS = {f"{tier}_{ore}_GEM": (ore, factor, raw * factor)
            for ore, raw in GEMS.items() for tier, factor in UNITS.items()}
for ore, raw in METALS.items():
    base = ore + "_ORE" if ore in ("MITHRIL", "TITANIUM") else ore
    PRODUCTS[base] = ore, 1, raw
    PRODUCTS["ENCHANTED_" + ore] = ore, 160, raw * 160


def require(ok, field):
    if not ok:
        raise ValueError("Mismatch: " + field)


def market():
    def get(path):
        with urllib.request.urlopen("https://api.hypixel.net/v2/" + path, timeout=25) as r:
            return json.load(r)
    items = {x["id"]: x for x in get("resources/skyblock/items")["items"]}
    bazaar = get("skyblock/bazaar")["products"]
    for key, (_, _, npc) in PRODUCTS.items():
        require(items[key]["npc_sell_price"] == npc and key in bazaar, key)
    print(len(PRODUCTS), "NPC prices and Bazaar product IDs matched")


def audit(d):
    counts = collections.Counter()
    for item, n in d["items"].items():
        ore, factor, _ = PRODUCTS[item.upper()]
        counts[ore] += factor*n
    require(dict(counts) == d["totals"], "base quantities")
    require(set(counts) == set(d["quotes"]), "quoted products")
    forced = set(filter(None, re.split(r"[,，、;；\s]+", d["countOnly"].upper())))
    shown = set()
    included = 0.0
    hours = d["elapsed"] / 3600000
    tax = d["tax"]["percent"] / 100
    require(0 <= tax < 1 and hours >= 0, "tax or elapsed")
    print("Included  Ore           Mined      Units/h     M est.        M/h  Venue")
    for ore, n in counts.items():
        keep = ("*" in forced or ore in forced) if forced else (
            100 * n >= d["minimumShare"] * counts.total())
        q = d["quotes"][ore]
        key = q["product"]
        name, factor, npc = PRODUCTS[key]
        require(name == ore and factor == (UNITS[d["valuationTier"]] if ore in GEMS else 1),
                ore + " product")
        require(q["npc"] == npc, ore + " NPC")
        best, venue = npc, "NPC*"
        if "gross" in q:
            net = q["gross"] * (1 - tax)
            require(math.isclose(net, q["net"]), ore + " tax")
            best, venue = max(npc, net), "NPC"
            if net > npc:
                venue = "Offer" if d["sellMode"] == "SELL_OFFER" else "BZ"
        made = n * best / factor
        require(venue == q["venue"] and math.isclose(best, q["selected"])
                and math.isclose(made, q["estimatedCoins"]), ore + " valuation")
        if keep:
            shown.add(ore)
            included += made
        qty = n / (UNITS[d["displayTier"]] if ore in GEMS else 1)
        def hourly(value):
            return f"{value / hours:.4f}" if hours else "-"
        print(f"{'yes' if keep else 'no':9} {ore:10} {qty:10.4f} {hourly(qty):>12} "
              f"{made / 1e6:10.4f} {hourly(made / 1e6):>10}  {venue}")
    require(shown == set(d["shown"]), "visible columns")
    require(math.isclose(included, d["includedCoins"]), "included coins")
    if "gemstoneCoins" in d:
        gems=sum(d["quotes"][k]["estimatedCoins"] for k in shown if k in GEMS)
        require(math.isclose(gems,d["gemstoneCoins"]) and math.isclose(included-gems,d["metalCoins"],abs_tol=1e-6),"category totals")
    for key,row in d.get("fiesta",{}).items():
        npc={"GLOSSY_GEMSTONE":200000,"REFINED_MINERAL":100000}[key]
        net=row.get("gross",0)*(1-tax)
        require(math.isclose(row["unitPrice"],max(npc,net)),key+" unit price")
        qty=d["fiestaItems"].get(key,0)
        amount=qty*row["unitPrice"]
        require(qty==row["count"]==sum(x.get(key,0) for x in d["fiestaSources"].values()),key+" count")
        require(math.isclose(amount,row["estimatedCoins"]),key+" value")
        if d["fiestaElapsed"]>0:
            factor=3600000/d["fiestaElapsed"]
            require(math.isclose(qty*factor,row["unitsPerHour"]) and math.isclose(amount*factor,row["coinsPerHour"]),key+" rates")
        print(f"Separate  {key}  {qty} @ {row['unitPrice']:,.2f} = {amount:,.2f}")
    print(f"OK: {included:,.2f} estimated coins in {hours * 3600:.3f} active seconds.")
    print("Arithmetic only. Missing or misattributed drops cannot be detected from a snapshot.")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("export", nargs="?", type=pathlib.Path)
    p.add_argument("--market", action="store_true", help="Also verify public Hypixel item data. Never uploads the snapshot.")
    args = p.parse_args()
    if not args.market and args.export is None:
        p.error("provide an export JSON or --market")
    if args.market:
        market()
    if args.export:
        audit(json.loads(args.export.read_text(encoding="utf-8-sig")))
