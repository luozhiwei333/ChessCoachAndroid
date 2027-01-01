"""Research-only inventory of public CN JCC combat field evidence.

The official website namespace is mode 19/S20 (棱彩音乐盛典), distinct
from the local project S19 label. Public source version 19.19.4 is NOT
an established mobile-client patch. No game data/skill text is exported.
The script describes public display semantics and lexical evidence only.
No field is approved for a calibrated simulation or production scoring.
"""
from collections import Counter
from decimal import Decimal, InvalidOperation
from hashlib import sha256
import json
import re
import time
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

SOURCES={
    "detail_ui":("https://jcc.qq.com/js/927.7f1d6402.js",
                 "68f26daa21c2d0eeff11a933f7d8b48a3474613cab3d4c3e7383c8d3c94224bf"),
    "hero":("https://game.gtimg.cn/images/lol/act/jkzlk/js/19/19.19.4-S20/chess.js",
            "a607afc6f35917492e39f48be48a77ae3a1457e9a86142fd0f1f155d13250058"),
}

# These labels are the public website's explicit rendering, not an assertion
# of engine units, formulas, target rules or stat timing.
# (public label, missing independent mechanics evidence)
FIELDS={
    "initHP":("生命","health scale; starting state and modifiers"),
    "initAttackDamage":("物攻","actual per-hit damage; damage and critical modifiers"),
    "attackRange":("攻击距离","distance unit; hex metric; range and target rules"),
    "attackSpeed":("攻速","time unit; animation/windup, delay, caps"),
    "armor":("护甲","physical damage reduction formula; penetration"),
    "magicResist":("魔抗","magic damage reduction formula; penetration"),
    "initMP":("初始法力值","starting mana scale; mana gain and cast mechanics"),
    "maxMP":("法力值","maximum/cast threshold semantics; mana gain, lock, reset"),
    "criticalStrikeChance":("暴击率","percentage versus normalized probability; crit multiplier/caps"),
}

def get(key):
    u,digest=SOURCES[key]
    req=Request(u,headers={"Referer":"https://jcc.qq.com/",
                          "User-Agent":"JCC research metadata audit"})
    for attempt in range(2):
        try:
            with urlopen(req,timeout=25) as r:
                if r.geturl()!=u:
                    raise RuntimeError("Unexpected redirect")
                b=r.read(2*1024*1024+1)
            break
        except HTTPError as exc:
            if attempt or exc.code not in (502,503,504):
                raise
        except URLError as exc:
            if attempt or not isinstance(exc.reason, (TimeoutError, ConnectionResetError, ConnectionAbortedError)):
                raise
        except (TimeoutError, ConnectionResetError, ConnectionAbortedError):
            if attempt:
                raise
        print("TRANSIENT_SOURCE_RETRY",key,flush=True)
        time.sleep(2)
    actual=sha256(b).hexdigest()
    print("SOURCE",key,u,len(b),actual,flush=True)
    if actual!=digest:
        raise RuntimeError("Source drift")
    return b.decode("utf-8-sig")

def ui_labels(js):
    """Bind explicit nearby UI label and target field, not a bare keyword.
    The pinned official detail bundle renders slash-separated values.
    """
    return {
        key: bool(re.search(re.escape('"'+label+'："+')+
                    r"\w+\._s\(\w+\.hero_data\."+re.escape(key)+
                    r'\.join\("/"\)\)',js))
        for key,(label,_) in FIELDS.items()
    }

def numeric(value):
    if isinstance(value,bool) or not isinstance(value,(int,float,str)):
        return None
    try:
        d=Decimal(str(value))
    except InvalidOperation:
        return None
    if not d.is_finite() or d<0:
        return None
    return d

def official_groups(obj):
    """Decode the previously verified production SDK star-key schema.
    The independent previous audit checked source mode/name, SDK and
    four-row grouping; here we restrict to that same pinned raw snapshot.
    """
    if str(obj.get("setId"))!="19" or not isinstance(obj.get("data"),dict):
        raise ValueError("Unexpected mode/data")
    groups={}
    for key,row in obj["data"].items():
        if (str(row.get("setid"))!="19" or str(row.get("heroType"))!="0"
                or str(row.get("showHeroTag"))!="1"):
            continue
        if "$star" in row or "$same_id" in row or not re.fullmatch(r"[1-4]\d+",key):
            raise ValueError("Unexpected star grouping")
        groups.setdefault(key[1:],{})[int(key[0])]=row
    for rows in groups.values():
        if set(rows)!={1,2,3,4} or len({r.get("name") for r in rows.values()})!=1:
            raise ValueError("Incomplete or inconsistent groups")
    return groups

def profile(groups, field):
    vals=[numeric(r.get(field)) for g in groups.values() for r in g.values()]
    known=[x for x in vals if x is not None]
    complete=[]
    for g in groups.values():
        rowvals=[numeric(g[i].get(field)) for i in range(1,5)]
        if None not in rowvals:
            complete.append(rowvals)
    # Aggregate only; no named champion/individual positional values exported.
    return {
        "numeric_rows":len(known),
        "rows":len(vals),
        "positive_rows":sum(v>0 for v in known),
        "integer_rows":sum(v==v.to_integral_value() for v in known),
        "complete_groups":len(complete),
        "star_constant_groups":sum(len(set(g))==1 for g in complete),
        "min":str(min(known)) if known else None,
        "max":str(max(known)) if known else None,
    }

# Lexical presence only: not a game formula, target parser, cast geometry, or
# simulation dispatch. Multiple and even contradictory clauses may coexist.
TARGET_WORDING={
    "nearest_enemy":r"最近(?:的)?(?:\d+(?:名|个)?|若干)?敌人",
    "farthest_enemy":r"最远(?:的)?(?:\d+(?:名|个)?|若干)?敌人",
    "current_target":r"当前目标",
    "random_enemy_or_target":r"随机(?:的)?(?:\d+(?:名|个)?|若干)?(?:敌人|目标)",
    "all_enemies":r"所有敌人",
    "adjacent_cell":r"相邻(?:的)?格",
}
QUANTITY=re.compile(r"(?<![\d./-])(\d+(?:\.\d+)?(?:/\d+(?:\.\d+)?)*)\s*(格|秒)")

def lexical_inventory(desc):
    if not isinstance(desc,str) or not desc.strip():
        return None
    return {**{key: bool(re.search(pattern,desc)) for key,pattern in TARGET_WORDING.items()},
        "grid_wording": "格" in desc,
        "seconds_wording": "秒" in desc,
        "numeric_grid_wording":any(m.group(2)=="格" for m in QUANTITY.finditer(desc)),
        "numeric_seconds_wording":any(m.group(2)=="秒" for m in QUANTITY.finditer(desc)),
        "percent_wording":"%" in desc or "％" in desc,
        "has_formula_placeholder":"{" in desc or "}" in desc,
    }

def audit(groups, label_attestation):
    if not all(label_attestation.get(field,False) for field in FIELDS):
        raise ValueError("Missing pinned UI field binding")
    print("OFFICIAL_PUBLIC_DISPLAY_ONLY; no client patch equivalence")
    for field,(label,missing) in FIELDS.items():
        print("FIELD",field,label,profile(groups,field),
              "admission","not_engine_ready","missing",missing)
    text_counts=Counter()
    rows=0
    for g in groups.values():
        row=g[1]
        # Use one base line per entity so repeated star texts do not inflate.
        inv=lexical_inventory(row.get("skillDesc"))
        if inv is None:
            continue
        rows+=1
        text_counts.update(inv)
    print("SKILL_TEXT_LEXICAL_ENTITY_COUNTS",rows,dict(text_counts))
    print("NO_ENGINE_TARGET_OR_TIMING_INFERENCE")
    return text_counts

def main():
    ui=get("detail_ui")
    labels=ui_labels(ui)
    print("UI_FIELD_BINDINGS",labels)
    groups=official_groups(json.loads(get("hero")))
    if len(groups)!=94:
        raise ValueError("Pinned roster scope changed")
    print("GROUPS",len(groups),"ROWS",sum(len(g) for g in groups.values()))
    audit(groups,labels)

if __name__=="__main__":
    main()

