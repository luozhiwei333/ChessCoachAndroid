"""Compare visible panel fields with pinned website rows, never infer base stats."""
from fractions import Fraction
from hashlib import sha256
import json
from pathlib import Path
import sys

FIELDS = ("initHP", "initAttackDamage", "attackRange", "attackSpeed",
          "armor", "magicResist", "maxMP", "criticalStrikeChance")


def differences(groups, panel):
    star = panel["stars"]
    if type(star) is not int or star not in range(1, 5):
        raise ValueError("Invalid star")
    matches = [g for g in groups.values() if g[1]["name"] == panel["name"]]
    if len(matches) != 1:
        raise ValueError("Unknown or ambiguous identity")
    row = matches[0][star]
    values = panel["visible"]
    # Current mana is not initial mana. Other fields may include live modifiers.
    def number(value):
        n = Fraction(str(value))
        if n < 0:
            raise ValueError("Negative stat")
        return n
    return [key for key in FIELDS if number(row[key]) != number(values[key])]


def reviewed_context(panel, hz):
    """Stratify manual evidence, never infer current phase or unmodified stats."""
    tag = panel["context"]
    if (type(hz) is not int or hz <= 0 or type(panel["tick"]) is not int
            or type(tag["second"]) is not int or tag["second"] < 1
            or panel["tick"] // hz != tag["second"]):
        raise ValueError("Panel outside reviewed second")
    if tag["phase"] not in ("preparation", "combat", "unknown"):
        raise ValueError("Unknown phase tag")
    slots = panel["occupied"]
    if type(slots) is not int or not 0 <= slots <= 3:
        raise ValueError("Invalid equipment count")
    return tag["phase"], "empty" if slots == 0 else "equipped"


def main(snapshot):
    from audit_jcc_official_schema import SOURCES, group_stars
    raw = snapshot.read_bytes()
    if sha256(raw).hexdigest() != SOURCES["hero"][1]:
        raise ValueError("Expected pinned website snapshot")
    groups = group_stars(json.loads(raw))
    data = json.loads((Path(__file__).parents[2] / "docs/JCC_PANEL_OBSERVATIONS.json")
                      .read_text(encoding="utf8"))
    for panel in data["panels"]:
        diff = differences(groups, panel)
        phase, gear = reviewed_context(panel, data["hz"])
        print(panel["tick"], panel["context"]["stage"], phase, gear, "equal",
              len(FIELDS) - len(diff), "different", diff)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
