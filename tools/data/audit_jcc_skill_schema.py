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


def unique_literal_pairs(brief,details):
    """Associate only an independently unique raw literal suffix.
    Position and numeric equality are evidence, not an executable formula.
    Duplicate values in either field are ambiguous even if order agrees.
    Return only local indices and exact nonempty prefix for cross-star checks.
    """
    parsed=vectors(brief)
    if parsed is None or not isinstance(details,str) or not details.strip():
        return {}
    parts=tuple("/".join(v) for v in parsed)
    tails=detail_tails(details)
    counts=Counter(parts)
    tail_counts=Counter(tails)
    result={}
    fields=details.split("|")
    for bi,part in enumerate(parts):
        if counts[part]!=1 or tail_counts[part]!=1:
            continue
        di=tails.index(part)
        match=DETAIL_TAIL.search(fields[di])
        prefix=fields[di][:match.start(1)].strip()
        if prefix:
            result[bi]=(di,prefix)
    return result


def cross_star_literal_evidence(rows):
    """Require same unique link and prefix across all four raw records.
    Do not publish labels, names or values and do not infer skill semantics.
    """
    if set(rows)!={1,2,3,4}:
        raise ValueError("Incomplete star group")
    pairs=[unique_literal_pairs(rows[s].get("skillBriefValue"),rows[s].get("skillValueDesc"))
           for s in (1,2,3,4)]
    data=[vectors(rows[s].get("skillBriefValue")) for s in (1,2,3,4)]
    baseline=pairs[0]
    retained={i:link for i,link in baseline.items()
              if all(other.get(i)==link for other in pairs[1:])}
    extension=0
    if all(v is not None for v in data):
        a,b,c,d=data
        for i in retained:
            if (all(i<len(v) for v in data) and len(a[i])==3 and
                a[i]==b[i]==c[i] and len(d[i])==4 and d[i][:3]==a[i]):
                extension+=1
    expected=len(data[0]) if data[0] is not None else 0
    lengths_equal=expected>0 and all(v is not None and len(v)==expected for v in data)
    return {"first_star_segments":expected,"first_star_unique":len(baseline),
            "stable_four_star_unique":len(retained),"stable_three_to_four":extension,
            "stable_reordered_unique":sum(i!=link[0] for i,link in retained.items()),
            "all_segments_stable_unique":lengths_equal and len(retained)==expected,
            "all_segments_stable_three_to_four":lengths_equal and extension==expected}


def cross_star_literal_blockers(rows):
    """Disjoint first blocker for each formerly unique first-star link.

    Diagnose evidence coverage, not why the publisher changed the field.
    Do not normalize prefixes or promote links rejected by the strict audit.
    """
    if set(rows)!={1,2,3,4}:
        raise ValueError("Incomplete star group")
    pairs=[unique_literal_pairs(rows[s].get("skillBriefValue"),rows[s].get("skillValueDesc"))
           for s in (1,2,3,4)]
    counts=Counter()
    for i,(di,prefix) in pairs[0].items():
        for star,other in enumerate(pairs[1:],2):
            link=other.get(i)
            if link is None:
                reason="no_unique_link"
            elif link[0]!=di:
                reason="detail_index_changed"
            elif link[1]!=prefix:
                reason="prefix_changed"
            else:
                continue
            counts[f"first_star{star}_{reason}"]+=1
            break
        else:
            counts["stable_all_four"]+=1
    if sum(counts.values())!=len(pairs[0]):
        raise ValueError("Blocker accounting mismatch")
    return counts


def literal_context(split, column, series):
    """Classify literal display labels, never infer damage type from a bonus."""
    if not (len(series[0])==3 and series[:3]==[series[0]]*3
            and len(series[3])==4 and series[3][:3]==series[0]):
        return "vector_not_three_to_four"
    if column!=0 or len(split)!=3:
        return "multiple_numbers"
    labels={"伤害：":"damage", "治疗：":"healing", "护盾：":"shield"}
    bonuses={"(【法术加成】)":"spell_bonus", "(【物理加成】)":"physical_bonus"}
    if split[0] not in labels or split[2] not in bonuses:
        return "other_wording"
    return labels[split[0]]+"_"+bonuses[split[2]]


def rewrite_positions(series):
    """One-based literal differences only when the shorter vectors agree."""
    if len(series)!=4 or [len(v) for v in series]!=[3,3,3,4] or series[:3]!=[series[0]]*3:
        return "uncomparable"
    changed=[str(i+1) for i in range(3) if series[0][i]!=series[3][i]]
    return "positions_"+"_".join(changed) if changed else "unchanged"


def prefix_shape_evidence(rows, contexts=None, rewrites=None):
    """Characterize numeric text drift without changing the strict association.

    Non-digit characters, signs, units, punctuation and spacing are kept exact.
    A varying numeric token may coincidentally equal the corresponding vector
    entry; record only that literal coincidence, never a formula or target rule.
    """
    if set(rows)!={1,2,3,4}:
        raise ValueError("Incomplete star group")
    pairs=[unique_literal_pairs(rows[s].get("skillBriefValue"),rows[s].get("skillValueDesc"))
           for s in (1,2,3,4)]
    vectors_by_star=[vectors(rows[s].get("skillBriefValue")) for s in (1,2,3,4)]
    counts=Counter()
    for i,(di,first_prefix) in pairs[0].items():
        links=[p.get(i) for p in pairs]
        if any(link is None or link[0]!=di for link in links):
            counts["later_link_missing_or_changed"]+=1
            continue
        prefixes=[link[1] for link in links]
        if all(p==first_prefix for p in prefixes):
            counts["exact_prefix_all_four"]+=1
            continue
        split=[re.split(r"([0-9]+(?:\.[0-9]+)?)",p) for p in prefixes]
        skeleton=split[0][::2]
        if any(parts[::2]!=skeleton for parts in split[1:]):
            counts["non_numeric_structure_changed"]+=1
            continue
        counts["numeric_tokens_only_changed"]+=1
        if any(v is None or i>=len(v) or len(v[i])<=star for star,v in enumerate(vectors_by_star)):
            counts["numeric_token_vector_unavailable"]+=1
            continue
        current=[v[i][star] for star,v in enumerate(vectors_by_star)]
        positions=[j for j,tokens in enumerate(zip(*(parts[1::2] for parts in split)))
                   if len(set(tokens))>1 and list(tokens)==current]
        matches=len(positions)
        if matches==1 and contexts is not None:
            series=[v[i] for v in vectors_by_star]
            context=literal_context(split[0],positions[0],series)
            contexts[context]+=1
            if context=="vector_not_three_to_four" and rewrites is not None:
                rewrites[rewrite_positions(series)]+=1
        counts["numeric_token_exact_current_star_match" if matches==1 else
               "numeric_token_multiple_matches" if matches>1 else "numeric_token_no_match"]+=1
    coverage=sum(counts[k] for k in ("later_link_missing_or_changed","exact_prefix_all_four",
                    "non_numeric_structure_changed","numeric_tokens_only_changed"))
    numeric_total=sum(counts[k] for k in ("numeric_token_vector_unavailable",
                      "numeric_token_exact_current_star_match","numeric_token_multiple_matches",
                      "numeric_token_no_match"))
    if coverage!=len(pairs[0]) or numeric_total!=counts["numeric_tokens_only_changed"]:
        raise ValueError("Prefix shape coverage mismatch")
    return counts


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


# Count literal enemy-distance phrases, not basic attack or target rules.
# A single description can mention an upgrade or the same phrase twice.
DISTANCE_PHRASE=re.compile(
    r"(?<![0-9.格内个名])(?:(?P<radius>[0-9]+)格内)?(?:(?P<before>[0-9]+)[个名])?"
    r"(?:相距|距离)?(?P<direction>最近|最远)(?:距离)?"
    r"(?P<exclude>且暂未沉醉)?的(?:(?P<after>[0-9]+)[个名])?敌人")


def distance_scope(rows):
    if set(rows)!={1,2,3,4}:
        raise ValueError("Incomplete star group")
    signatures=[]
    for star in range(1,5):
        text=rows[star].get("skillDesc")
        if not isinstance(text,str) or not text.strip():
            raise ValueError("Missing skill description")
        matches=list(DISTANCE_PHRASE.finditer(text))
        if len(matches)!=len(re.findall("最近|最远",text)):
            return "unresolved_phrase"
        signatures.append(tuple(m.group() for m in matches))
    if any(s!=signatures[0] for s in signatures[1:]):
        if all(len(s)==1 for s in signatures):
            raw=[s[0] for s in signatures]
            if len({re.sub("[0-9]+","",p) for p in raw})==1:
                links=[DISTANCE_PHRASE.fullmatch(p) for p in raw]
                if all(m["direction"]=="最近" and m["before"] and not m["after"]
                       and not m["radius"] and not m["exclude"] for m in links):
                    return "nearest_count_drift_"+"_".join(m["before"] for m in links)
        return "changed_across_stars"
    if not signatures[0]:
        return "no_distance_word"
    if len(set(signatures[0]))!=1:
        return "multiple_distinct_phrases"
    m=DISTANCE_PHRASE.fullmatch(signatures[0][0])
    if m["before"] and m["after"]:
        return "unresolved_phrase"
    parts=["nearest" if m["direction"]=="最近" else "farthest"]
    if m["radius"]:
        parts.append("within_"+m["radius"])
    if m["exclude"]:
        parts.append("explicit_exclusion")
    count=m["before"] or m["after"]
    parts.append("count_"+count if count else "count_unspecified")
    return "_".join(parts)


def distance_role(text, match):
    """Local wording adjacent to one enemy phrase. No inference across clauses."""
    before,after=text[:match.start()],text[match.end():]
    if before.endswith("引导向") and after.startswith("，对第一个命中的敌人"):
        return "aim_then_first_hit"
    if before.endswith("分摊给") or (before.endswith("由") and after.startswith("分摊")):
        return "shared"
    if before.endswith("向") and after.startswith(("发射","投掷","掷出","踢出")):
        return "launch_direction"
    if before.endswith("对") and after.startswith("造成"):
        return "effect_wording"
    if after.startswith("受到的伤害提升"):
        return "damage_taken_modifier"
    if before.endswith("使") and after.startswith("沉醉"):
        return "status_wording"
    return "unresolved"


def distance_roles(rows):
    """One category per group. Role stability does not imply stable counts."""
    if set(rows)!={1,2,3,4}:
        raise ValueError("Incomplete star group")
    signatures=[]
    for star in range(1,5):
        text=rows[star].get("skillDesc")
        if not isinstance(text,str) or not text.strip():
            raise ValueError("Missing skill description")
        roles=tuple((m["direction"],distance_role(text,m)) for m in DISTANCE_PHRASE.finditer(text))
        if len(roles)!=len(re.findall("最近|最远",text)):
            return "unresolved"
        signatures.append(roles)
    if any(s!=signatures[0] for s in signatures[1:]):
        return "changed_roles"
    if not signatures[0]:
        return "no_distance_word"
    if len(set(signatures[0]))!=1:
        return "multiple_roles"
    direction,role=signatures[0][0]
    if role=="unresolved":
        return role
    return ("nearest_" if direction=="最近" else "farthest_")+role


def audit(groups):
    if len(groups)!=94:
        raise ValueError("Wrong pinned roster scope")
    shapes=Counter()
    per_star={s:Counter() for s in (1,2,3,4)}
    cue_counts=Counter()
    literal_counts=Counter()
    blocker_counts=Counter()
    prefix_counts=Counter()
    contexts=Counter()
    rewrites=Counter()
    scopes=Counter()
    roles=Counter()
    for rows in groups.values():
        if set(rows)!={1,2,3,4}:
            raise ValueError("Incomplete star group")
        shapes.update(star_vector_shape(rows))
        literal_counts.update(cross_star_literal_evidence(rows))
        blocker_counts.update(cross_star_literal_blockers(rows))
        prefix_counts.update(prefix_shape_evidence(rows,contexts,rewrites))
        scopes[distance_scope(rows)]+=1
        roles[distance_roles(rows)]+=1
        for s,r in rows.items():
            per_star[s].update(detail_association(r.get("skillBriefValue"),r.get("skillValueDesc")))
        cue_counts.update(cues(rows[1].get("skillDesc")))
    for s,counts in per_star.items():
        print("SKILL_SUFFIX_ONLY",s,dict(sorted(counts.items())))
    print("SKILL_VECTOR_SHAPE_ONLY",dict(sorted(shapes.items())))
    print("PUBLIC_POSITION_CUES_ONLY",dict(sorted(cue_counts.items())))
    print("CROSS_STAR_UNIQUE_LITERAL_ONLY",dict(sorted(literal_counts.items())))
    if (sum(blocker_counts.values())!=literal_counts["first_star_unique"] or
        blocker_counts["stable_all_four"]!=literal_counts["stable_four_star_unique"]):
        raise ValueError("Cross-star aggregate accounting mismatch")
    print("CROSS_STAR_FIRST_BLOCKER_ONLY",dict(sorted(blocker_counts.items())))
    if prefix_counts["exact_prefix_all_four"]!=literal_counts["stable_four_star_unique"]:
        raise ValueError("Prefix shape stable count mismatch")
    print("CROSS_STAR_PREFIX_SHAPE_ONLY",dict(sorted(prefix_counts.items())))
    if sum(contexts.values())!=prefix_counts["numeric_token_exact_current_star_match"]:
        raise ValueError("Literal context coverage mismatch")
    print("DISPLAY_LABEL_BONUS_ONLY",dict(sorted(contexts.items())))
    if sum(rewrites.values())!=contexts["vector_not_three_to_four"] or sum(scopes.values())!=len(groups):
        raise ValueError("Distance or rewrite coverage mismatch")
    print("DISPLAY_VECTOR_REWRITE_ONLY",dict(sorted(rewrites.items())))
    print("DISTANCE_PHRASE_ONLY",dict(sorted(scopes.items())))
    if sum(roles.values())!=len(groups) or roles["no_distance_word"]!=scopes["no_distance_word"]:
        raise ValueError("Distance role coverage mismatch")
    print("DISTANCE_ROLE_WORDING_ONLY",dict(sorted(roles.items())))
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
