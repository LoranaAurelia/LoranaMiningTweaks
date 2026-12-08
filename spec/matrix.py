"""Generate the planned CI matrix offline. No game compatibility is implied."""
import json
from pathlib import Path
import re


def require(ok, message):
    if not ok:
        raise ValueError(message)


def build_matrix(targets, snapshot):
    require(targets["schema"] == 1, "Unsupported target schema")
    lanes = targets["active"]
    ids = [v["id"] for v in lanes]
    deferred = targets["deferred"]
    require(len(set(ids + deferred)) == len(ids + deferred), "Duplicate or overlapping lanes")
    require(targets["primary"] in ids, "Primary target must be active")
    games = set()
    rows = []
    for lane in lanes:
        key = lane["id"]
        tests = lane["test"]
        require(lane["compile"] in tests and lane["native"], f"Missing compile test or renderer for {key}")
        require(set(lane["native"]).isdisjoint(lane["optional"]), "Ambiguous backend")
        for game in tests:
            require(re.fullmatch(r"\d+\.\d+(?:\.\d+)?", game), f"Expected exact release: {game}")
            require(not any(game == d or game.startswith(d + ".") for d in deferred), f"Deferred: {game}")
            require(game not in games, f"Repeated test: {game}")
            games.add(game)
            for mod in ("fabric-api", "fabric-language-kotlin", "skyhanni", "oneconfig"):
                a = snapshot["artifacts"].get(mod, {}).get(game)
                require(a and a.get("versionId") and a.get("version") and
                        re.fullmatch("[0-9a-f]{128}", a.get("sha512", "")),
                        f"Missing or malformed candidate: {mod} {game}")
        rows.append(dict(lane, primary=(key == targets["primary"])))
    return {"include": rows}


if __name__ == "__main__":
    def read(name):
        return json.loads(Path(__file__).with_name(name).read_text(encoding="utf-8-sig"))
    print(json.dumps(build_matrix(read("targets.json"), read("dependency-candidates.json"))))
