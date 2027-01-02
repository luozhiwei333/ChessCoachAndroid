"""Research-only audit of official JCC public schema and catalogue identity.
No raw source data exported, no runtime import, no client patch inference.
All official sources below were retrieved as public URLs on 2027-01-01.
"""
from collections import Counter
from fractions import Fraction
from hashlib import sha256
import json
from pathlib import Path
import re
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

BASE = "https://game.gtimg.cn/images/lol/act/jkzlk/js/"
PREFIX = BASE + "19/19.19.4-S20/"
SOURCES = {
    "config": ("https://jcc.qq.com/data-js/basicConfig.js",
               "cc26ff3f327db533c6ece2b737436931c0e3879f7f14bdc73b4863e068cb04f2"),
    "index": (BASE + "config/versiondataconfig.js",
              "d9f886caed1fdf4fd83eda9def7a55dd50ae9805a91b7fc7bf2008b83cd779ff"),
    "sdk": ("https://jcc.qq.com/act/JCCFramework/JCCFrameworkChina.umd.js",
            "7fe270c8b56328e5323f77bc619ddfd65e1bea4cb5f521e102801bbbb52a9de2"),
    "hero_ui": ("https://jcc.qq.com/js/259.15bb4bea.js",
                "fb4ce39a4f56a1294ebf3a1f50b189690835a769c314a8f67ba4332cad7a361c"),
    "hero": (PREFIX + "chess.js",
             "a607afc6f35917492e39f48be48a77ae3a1457e9a86142fd0f1f155d13250058"),
    "race": (PREFIX + "race.js",
             "2d36a0d6798c224cdaa4c174d8a6858195e8c91535cbd262721634b592ecda50"),
    "job": (PREFIX + "job.js",
            "bef2194a7706058cdb8d5911ea6501d739d5d0ec31b95a76e9de6b896402505f"),
}

# Official field naming only. Historical values are not current-client claims.
from audit_jcc_public_battle_data import ANNOUNCED, numeric, STAT_FIELDS

def fetch(which):
    url, digest = SOURCES[which]
    # Only the pinned exact production source; no login, no redirects elsewhere.
    req = Request(url, headers={"Referer": "https://jcc.qq.com/",
            "User-Agent": "JCC research metadata audit"})
    # Retry only once for a transient interruption of this exact source.
    # In particular do not retry certificate, authentication or source-drift errors.
    for attempt in range(2):
        try:
            with urlopen(req, timeout=25) as response:
                if response.geturl() != url:
                    raise RuntimeError("Unexpected redirect")
                binary = response.read(2 * 1024 * 1024 + 1)
            break
        except HTTPError as error:
            if attempt or error.code not in (502, 503, 504):
                raise
        except URLError as error:
            if attempt or not isinstance(error.reason, (TimeoutError, ConnectionResetError, ConnectionAbortedError)):
                raise
        except (TimeoutError, ConnectionResetError, ConnectionAbortedError):
            if attempt:
                raise
        print("TRANSIENT_RETRY", which, flush=True)
        time.sleep(1)
    actual = sha256(binary).hexdigest()
    print("SOURCE", which, url, len(binary), actual, flush=True)
    if actual != digest:
        raise RuntimeError("Source drift: review snapshot before comparison")
    return binary.decode("utf-8-sig")

def active_tabs(config):
    """Parse known one-object-per-line official configuration shape, not JS execution."""
    scope = config.split("season_tabs:", 1)
    if len(scope) != 2:
        raise ValueError("Missing season_tabs")
    lines = scope[1].splitlines()
    tabs = []
    for line in lines:
        line = line.strip()
        if line.startswith("]"):
            break
        if not line.startswith("{"):
            continue
        fields = {}
        for m in re.finditer(r"\b(mode|season|name|set_name|sdk)\s*:\s*(['\"])(.*?)\2", line):
            fields.setdefault(m.group(1), m.group(3))
        if all(k in fields for k in ("mode", "season", "name", "set_name", "sdk")):
            tabs.append(fields)
    return tabs

def named_tab(tabs, name):
    matches = [x for x in tabs if x["name"] == x["set_name"] == name]
    if len(matches) != 1:
        raise ValueError("Season name missing/ambiguous")
    return matches[0]

def schema_evidence(sdk):
    # Source-specific evidence, not a generic heuristic over arbitrary record keys.
    # Check already-pinned official transform binds star to prefix and suffix to
    # same-id, then sorts each grouped vector by star.
    markers = ("dealCommOriginChessData", ".$star=+e[0]",
               "e.substring(1)", ".$same_id=n",
               "n.sort((e,t)=>e.$star-+t.$star)", "Mode19S20")
    return all(marker in sdk for marker in markers)

def display_schema_evidence(sdk):
    """Confirm the exact production Mode19S20 hero-data call chain.
    This does not establish actual game purchase/debit semantics.
    """
    # The pinned SDK exports mode19/S20 -> Fp -> qp -> Kp -> Wp -> Up
    # -> R -> Je (shared transform), whose displayed price is derived
    # from sellPrice, not the raw price field.
    markers = ("Mode19S20:ym", "MODE_NAME:`Mode19S20`},Fp)",
        "getModeGameData:()=>qp", "mode:`19`,season:`20`",
        "V(Kp,e.arrNameData,t)", "Kp={hero:Wp,chess:Up",
        "Wp=e=>Up(e)", "datakey:`mode19s20chess`",
        "let r=R(e),i=Rp(e)", "R=function()", "return Je(t,n,e)")
    if not all(m in sdk for m in markers):
        return False
    # Delimit the shared transform: do not accidentally accept the other
    # SDK branches which instead select raw price with a fallback.
    start=sdk.find("var Je=")
    end=sdk.find("return c.sort",start)
    return start>=0 and end>start and "price:y.sellPrice" in sdk[start:end]

def display_ui_evidence(ui):
    # The pinned official hero-list bundle labels its selector "费用"
    # and displays the SDK's price in the same component.
    return ('placeholder:"费用"' in ui and 't._s(e.price)' in ui
            and 'staticClass:"icon-price"' in ui)

def checked_index(records, tab):
    matches = [r for r in records if r.get("name") == tab["name"]
               and r.get("mode") == tab["mode"]
               and r.get("season") == tab["season"]
               and r.get("version") == "19.19.4" and r.get("lang") == "CN"]
    if len(matches) != 1:
        raise ValueError("Pinned CN version missing/ambiguous")
    row = matches[0]
    if any(BASE + row.get(field, "").lstrip("/") != SOURCES[which][0]
           for field, which in (("herourl","hero"),("raceurl","race"),("joburl","job"))):
        raise ValueError("Official index paths differ")
    return row

def scoped_data(obj):
    if obj.get("setId") != "19" and obj.get("setId") != 19:
        raise ValueError("Mode mismatch")
    if not isinstance(obj.get("data"), dict):
        raise ValueError("Invalid public data")
    return obj["data"]

def group_stars(obj):
    """Only use source-proven fallback schema for this pinned source.
    Any explicit star/same-id or malformed group is rejected, not repaired.
    """
    groups = {}
    for key, row in scoped_data(obj).items():
        if str(row.get("setid")) != "19":
            continue
        if str(row.get("heroType")) != "0" or str(row.get("showHeroTag")) != "1":
            continue
        if "$star" in row or "$same_id" in row:
            raise ValueError("Unexpected explicit identity schema")
        if not re.fullmatch(r"[1-4][0-9]+", key):
            raise ValueError("Malformed star/key")
        star, ident = int(key[0]), key[1:]
        groups.setdefault(ident, {})[star] = row
    for rows in groups.values():
        if set(rows) != {1,2,3,4}:
            raise ValueError("Incomplete star rows")
        sig = lambda r: (r.get("name"),r.get("price"),r.get("species"))
        if any(sig(x) != sig(rows[1]) for x in rows.values()):
            raise ValueError("Identity changes across star rows")
        classes = {r.get("class") for r in rows.values()}
        # The pinned snapshot uses -1 at star 1 and 0 at higher stars
        # for 12 groups. Do not infer their actual traits from higher rows.
        if len(classes) > 1 and not (rows[1].get("class") == "-1"
                                     and classes <= {"-1","0"}):
            raise ValueError("Unexpected class change across star rows")
    return groups

def trait_names(obj, kind):
    # Official race rows use setid; official job rows use setID.
    scope_key = {"race":"setid","job":"setID"}[kind]
    out = {}
    for k, v in scoped_data(obj).items():
        if str(v.get(scope_key)) == "19" and str(v.get("id")) == k and v.get("name"):
            out[k] = v["name"]
    if not out:
        raise ValueError("No in-scope traits")
    return out

def signature(row, race, job, cost_field="price"):
    if cost_field not in ("price","sellPrice"):
        raise ValueError("Unknown cost field")
    traits = []
    for key, names in (("species",race),("class",job)):
        raw = row.get(key)
        if not isinstance(raw,str) or not raw:
            return None
        for code in raw.split("|"):
            if code == "-1":
                continue
            if code not in names:
                return None
            traits.append(names[code])
    if len(traits) != len(set(traits)):
        return None
    cost = str(row.get(cost_field))
    if not cost.isdigit():
        return None
    name = row.get("name")
    if not isinstance(name,str) or not name:
        return None
    return name, int(cost), frozenset(traits)

def local_sig(row):
    # Keep local names/IDs unchanged; parenthetical variants are not merged.
    return row["name"].split("（",1)[0], row["cost"], frozenset(row["traits"])

def roster_matches(local, groups, race, job, cost_field="price"):
    signatures = {ident:signature(rows[1],race,job,cost_field) for ident, rows in groups.items()}
    local_sigs = Counter(local_sig(row) for row in local)
    by_sig = {}
    for ident, sig in signatures.items():
        if sig is not None:
            by_sig.setdefault(sig, []).append(ident)
    result = {}
    for row in local:
        sig = local_sig(row)
        ids = by_sig.get(sig,[])
        if len(ids) == 1 and local_sigs[sig] == 1:
            result[row["id"]] = ids[0]
    return result

def star_audit(groups):
    """Compare hypotheses on observed rows only. Never fill in missing stats."""
    if not groups:
        raise ValueError("Missing groups")
    changed = Counter()
    counts = Counter()
    for rows in groups.values():
        if set(rows) != {1, 2, 3, 4}:
            raise ValueError("Incomplete star group")
        cost = str(rows[1].get("sellPrice"))
        if cost not in {"1", "2", "3", "4", "5", "7"}:
            raise ValueError("Unexpected display cost")
        for field in STAT_FIELDS:
            values = [rows[i].get(field) for i in range(1, 5)]
            if not all(numeric(v) for v in values):
                raise ValueError("Invalid stat")
            a, b, c, d = (Fraction(str(v)) for v in values)
            for level, (left, right) in enumerate(((a,b), (b,c), (c,d)), 1):
                changed[field, level] += int(left != right)
            if field not in ("initHP", "initAttackDamage"):
                continue
            factor = Fraction(9, 5) if field == "initHP" else Fraction(3, 2)
            # Both third-star hypotheses use round-half-up on the final product.
            for method, base, prediction, actual in (
                ("second", a, a * factor, b),
                ("direct_third", a, a * factor * factor, c),
                ("from_second", b, b * factor, c),
            ):
                if base == 0:
                    result = "zero_base"
                elif int(prediction + Fraction(1, 2)) == actual:
                    result = "match"
                else:
                    result = "different"
                counts[field, method, cost, result] += 1
    return changed, counts


def report_stars(groups):
    if len(groups) != 94:
        raise ValueError("Pinned catalogue incomplete")
    changed, counts = star_audit(groups)
    for field in STAT_FIELDS:
        print("STAR_CHANGED", field, [changed[field, i] for i in (1, 2, 3)])
    for field, method, cost in sorted({key[:3] for key in counts}):
        print("STAR_HYPOTHESIS", field, method, "display_cost", cost,
              "match_diff_zero", [counts[field, method, cost, status]
                                  for status in ("match", "different", "zero_base")])


def historic_stats(groups, references=ANNOUNCED):
    by_name = {}
    for rows in groups.values():
        row = rows[1]
        by_name.setdefault(row["name"],[]).append(row)
    statuses = []
    for _, name, field, expected in references:
        candidates = by_name.get(name,[])
        if len(candidates) != 1:
            statuses.append("name_ambiguous")
        elif not numeric(candidates[0].get(field)):
            statuses.append("unknown")
        else:
            statuses.append("match" if float(candidates[0][field])==expected else "different")
    return statuses

# Existing manually labelled held-out shop frames from the user's recording,
# score_shop_holdout.py CASES, native archive SHA
# 66cc00cc52d77dafee74e46803df59f94f12956e1769b8fbfafa914744134fe9.
# Unique visible name/cost pairs only: not new annotation or independent replay.
VIDEO_ANCHORS = (("凯南",1),("芸阿娜",1),("妮蔻",1),("伊泽瑞尔",2),("辛德拉",3),
    ("韦鲁斯",1),("贾克斯",2),("烈娜塔·戈拉斯克",2),("卡莎",3),("凯尔",4),
    ("卡尔萨斯",2),("赛娜",3),("希瓦娜",4),("厄运小姐",5),("蔚",5))

def anchor_check(groups, anchors=VIDEO_ANCHORS):
    seen = Counter((r[1].get("name"),str(r[1].get("price"))) for r in groups.values())
    return sum(seen[(name,str(cost))]==1 for name,cost in anchors)

def main(root=Path(".")):
    config = fetch("config")
    tabs = active_tabs(config)
    target = named_tab(tabs,"棱彩音乐盛典")
    previous = named_tab(tabs,"英雄联盟传奇")
    if (target["mode"],target["season"],target["sdk"]) != ("19","S20","JCCFrameworkChina"):
        raise ValueError("Named official namespace changed")
    print("NAMED_NAMESPACE", target["mode"], target["season"], target["name"],
          "PREVIOUS", previous["mode"],previous["season"],previous["name"])
    row = checked_index(json.loads(fetch("index")),target)
    print("NAMED_INDEX", row["version"],row["version_start_time"],row["lang"])
    sdk = fetch("sdk")
    if not schema_evidence(sdk):
        raise ValueError("Pinned official transform does not confirm star encoding")
    if not display_schema_evidence(sdk):
        raise ValueError("Pinned production mode does not confirm public display-price path")
    if not display_ui_evidence(fetch("hero_ui")):
        raise ValueError("Pinned official hero list does not confirm public cost rendering")
    groups = group_stars(json.loads(fetch("hero")))
    race = trait_names(json.loads(fetch("race")),"race")
    job = trait_names(json.loads(fetch("job")),"job")
    local_obj = json.loads((root/"app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))
    if any(local_obj.get(k)!=v for k,v in
           {"productId":"jcc_cn","region":"CN","setId":"19","gamePatch":"19.2d"}.items()):
        raise ValueError("Local scope changed")
    local = local_obj["data"]
    if len(local)!=94:
        raise ValueError("Local roster changed")
    mapped = roster_matches(local,groups,race,job)
    print("SDK_STAR_ROWS",len(groups),sum(len(r) for r in groups.values()),
          "star1_numeric",sum(all(numeric(r[1].get(k)) for k in STAT_FIELDS) for r in groups.values()))
    print("FULL_TRAIT_COST_NAME_CANDIDATE_MATCHES",len(mapped),"of",len(local))
    print("EXISTING_VIDEO_UNIQUE_NAME_COST_ANCHORS",anchor_check(groups),"of",len(VIDEO_ANCHORS))
    print("UNMATCHED_LOCAL_ORDINALS",[i+1 for i,r in enumerate(local) if r["id"] not in mapped])
    display_mapped = roster_matches(local,groups,race,job,"sellPrice")
    print("OFFICIAL_PUBLIC_DISPLAY_COST_MATCHES",len(display_mapped),"of",len(local))
    print("DISPLAY_UNMATCHED_LOCAL_ORDINALS",[i+1 for i,r in enumerate(local) if r["id"] not in display_mapped])
    print("DISPLAY_COST_IS_SDK_FIELD_NOT_LIVE_PURCHASE_PRICE")
    variants = [x for x in local if x["name"].startswith("阿卡丽（")]
    print("AKALI_TRAIT_DISAMBIGUATION",sum(r["id"] in mapped for r in variants),"of",len(variants),
          "distinct_source_entities",len({mapped[r["id"]] for r in variants if r["id"] in mapped}))
    report_stars(groups)
    stats = historic_stats(groups)
    print("HISTORIC_STAR1_FIELD_CHECK",dict(Counter(stats)),"total",len(stats))
    print("RESEARCH_ONLY; source namespace distinct from local S19 label; not patch equivalence; no import")

if __name__=="__main__":
    main()

