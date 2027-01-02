"""Pinned CN web skill schema audit: vectors and wording only, never battle formulas."""
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import re
import sys

if __package__:
    from .audit_jcc_official_schema import SOURCES, group_stars, display_schema_evidence
    from .audit_jcc_combat_field_inventory import SOURCES as DETAIL_SOURCES
else:
    from audit_jcc_official_schema import SOURCES, group_stars, display_schema_evidence
    from audit_jcc_combat_field_inventory import SOURCES as DETAIL_SOURCES

NUMBER=r"[-+]?\d+(?:\.\d+)?(?:%|秒|格)?"
VECTOR=rf"{NUMBER}(?:/{NUMBER})*"
BRIEF=re.compile(VECTOR)
DETAIL_TAIL=re.compile(rf"(?:^|\s)({VECTOR})\s*$")
CUES={
    "neighbor":r"邻格|相邻(?:的)?(?:敌人|格|友军)",
    "radius":r"半径[^。；;，,]{0,12}格",
    "line":r"直线|一条线|同一排",
    "farthest":r"最远",
    "nearest":r"最近",
    "current_target":r"当前目标",
    "random":r"随机",
    "damage_based_target":r"造成最多伤害|造成最高伤害",
    "low_health":r"生命值最低|生命值最少|最低生命值",
    "movement":r"冲刺|跳向|跃向|传送|位移",
    "summon":r"召唤",
    "timed":r"每秒|持续[^。；;，,]{0,15}秒",
    "attack_trigger":r"每第[^。；;，,]{0,8}次攻击|每[^。；;，,]{0,8}次攻击",
    "physical_modifier":r"【物理加成】",
    "magic_modifier":r"【法术加成】",
    "health_modifier":r"【生命上限】",
}
POSITION_CUES=("neighbor","radius","line","farthest","nearest","current_target","random",
               "damage_based_target","low_health","movement","summon")


def sdk_binding(sdk,ui):
    if not display_schema_evidence(sdk):
        return False
    start=sdk.find("var Je=")
    end=sdk.find("return c.sort",start)
    section=sdk[start:end]
    return all(marker in section for marker in (
        "let y=n[0]", "skillBriefValue:y.skillBriefValue",
        "skillValueDesc:y.skillValueDesc&&y.skillValueDesc.split(`|`)",
        "skillDesc:y.skillDesc")) and 'innerHTML:t._s(t.render_data.skillDesc)' in ui


def vectors(text):
    if not isinstance(text,str) or not text.strip():
        return None
    parts=tuple(x.strip() for x in text.split("|"))
    if not all(BRIEF.fullmatch(x) for x in parts):
        return None
    return tuple(tuple(x.split("/")) for x in parts)


def detail_tails(text):
    if not isinstance(text,str) or not text.strip():
        return None
    result=[]
    for part in text.split("|"):
        match=DETAIL_TAIL.search(part)
        result.append(match.group(1) if match else None)
    return tuple(result)


def detail_association(brief,details):
    """Raw literal suffix comparisons only. Unparsed clauses are never formulas."""
    if not isinstance(brief,str) or not isinstance(details,str):
        raise ValueError("Missing skill metadata")
    parts=tuple(p.strip() for p in brief.split("|"))
    tails=detail_tails(details)
    if tails is None:
        raise ValueError("Empty details")
    return {
        "brief_segments":len(parts),
        "detail_segments":len(tails),
        "detail_suffixes":sum(x is not None for x in tails),
        "exact_order":parts==tails,
        "nonempty_multiset":Counter(x for x in parts if x)==Counter(x for x in tails if x),
    }


def star_vector_shape(rows):
    data=[vectors(rows[s].get("skillBriefValue")) for s in (1,2,3,4)]
    if any(v is None for v in data):
        return {"malformed":True}
    a,b,c,d=data
    prefix=len(a)==len(d) and all(y[:len(x)]==x and len(y) in (len(x),len(x)+1)
                                 for x,y in zip(a,d))
    full=len(a)==len(d) and all(len(x)==3 and len(y)==4 and y[:3]==x for x,y in zip(a,d))
    return {"well_formed":True,"stars123_equal":a==b==c,"star4_prefix":prefix,
            "every_segment_3_to_4":full}


def cues(desc):
    if not isinstance(desc,str) or not desc.strip():
        raise ValueError("Missing skill description")
    flags={k:bool(re.search(p,desc)) for k,p in CUES.items()}
    flags["multiple_position_cues"]=sum(flags[k] for k in POSITION_CUES)>=2
    flags["any_position_cue"]=any(flags[k] for k in POSITION_CUES)
    return flags


def audit(groups):
    if len(groups)!=94:
        raise ValueError("Wrong pinned roster scope")
    shapes=Counter()
    per_star={s:Counter() for s in (1,2,3,4)}
    cue_counts=Counter()
    for rows in groups.values():
        if set(rows)!={1,2,3,4}:
            raise ValueError("Incomplete star group")
        shapes.update(star_vector_shape(rows))
        for s,r in rows.items():
            per_star[s].update(detail_association(r.get("skillBriefValue"),r.get("skillValueDesc")))
        cue_counts.update(cues(rows[1].get("skillDesc")))
    for s,counts in per_star.items():
        print("SKILL_SUFFIX_ONLY",s,dict(sorted(counts.items())))
    print("SKILL_VECTOR_SHAPE_ONLY",dict(sorted(shapes.items())))
    print("PUBLIC_POSITION_CUES_ONLY",dict(sorted(cue_counts.items())))
    print("ENGINE_READY",0,"PATCH_MAPPING_UNVERIFIED", "NO_TRAINING_OR_ACTION")


def main(paths):
    if len(paths)!=3:
        raise ValueError("Supply three exact official files: chess.js SDK detail UI")
    checked=[]
    for path,digest in zip(paths,(SOURCES["hero"][1],SOURCES["sdk"][1],DETAIL_SOURCES["detail_ui"][1])):
        data=Path(path).read_bytes()
        if sha256(data).hexdigest()!=digest:
            raise ValueError("Pinned official source mismatch")
        checked.append(data.decode("utf-8-sig"))
    raw,sdk,ui=checked
    if not sdk_binding(sdk,ui):
        raise ValueError("Pinned skill binding unverified")
    audit(group_stars(json.loads(raw)))


if __name__=="__main__":
    main(sys.argv[1:])
