"""Compare named 19.2d announcement fields to two pinned public snapshots.

Research only: not a client-patch mapping or runtime data import. The script
never writes the raw public sources, guesses unannounced star values, or infers
effective dates from website file names. Output is a bounded evidence summary.
"""
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import re
import time
from urllib.request import Request, urlopen
from urllib.error import HTTPError, URLError

BASE = "https://game.gtimg.cn/images/lol/act/jkzlk/js/19/"
PINS = {
    "19.19.3": "d808fba8dc3549578eb7715fc14d17ead7e167820a846d1a01c102d574bd2ab4",
    "19.19.4": "a607afc6f35917492e39f48be48a77ae3a1457e9a86142fd0f1f155d13250058",
}
# Explicit publication evidence: official 19.2d announcement dated 12/24,
# https://weibo.com/ttarticle/p/show?id=2309405379363272523837
# Only five of the 14 lines explicitly name the physical/magical coefficient.
# The label aliases below are manually reviewed, not fuzzy numeric matching.
# None means announcement did not specify a scaling unit.
FIELDS = {
    ("安妮","护盾值"): ("护盾","法术加成"),
    ("贾克斯","伤害"): ("伤害","法术加成"),
    ("俄洛伊","治疗"): ("治疗",None),
    ("萨勒芬妮","伤害"): ("伤害",None),
    ("萨勒芬妮","额外音符伤害"): ("额外音符伤害",None),
    ("艾希","每支箭矢的伤害"): ("每支箭矢的伤害",None),
    ("莫德凯撒","猛击目标伤害"): ("猛击目标伤害",None),
    ("莫德凯撒","猛击圆形伤害"): ("猛击圆形伤害",None),
    ("伊泽瑞尔","伤害物理加成"): ("伤害","物理加成"),
    ("伊泽瑞尔","伤害法术加成"): ("伤害","法术加成"),
    ("辛德拉","伤害"): ("伤害",None),
    ("辛德拉","次要伤害"): ("次要伤害",None),
    ("烬","小提琴伤害"): ("小提琴伤害",None),
    ("烬","伤害物理加成"): ("伤害","物理加成"),
}
STAT_FIELDS=("initHP","initAttackDamage","attackRange","attackSpeed","armor",
             "magicResist","initMP","maxMP","criticalStrikeChance")
VECTOR=re.compile(r"(?<![\d./-])(\d+(?:/\d+)+)\s*$")
TERM=re.compile(r"(?<![\d.])(\d+)%?\(【(法术加成|物理加成)】\)")

def fetch(version):
    u=BASE+version+"-S20/chess.js"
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
            if attempt or not isinstance(exc.reason,(TimeoutError,ConnectionResetError,ConnectionAbortedError)):
                raise
        except (TimeoutError,ConnectionResetError,ConnectionAbortedError):
            if attempt:
                raise
        print("TRANSIENT_SOURCE_RETRY",version,flush=True)
        time.sleep(2)
    dg=sha256(b).hexdigest()
    print("SOURCE",u,len(b),dg,flush=True)
    if dg!=PINS[version]:
        raise RuntimeError("Source drift")
    data=json.loads(b)
    if str(data.get("setId"))!="19" or not isinstance(data.get("data"),dict):
        raise ValueError("Unexpected source mode")
    return data["data"]

def vec(text):
    if not isinstance(text,str) or not re.fullmatch(r"\d+(?:/\d+)+",text):
        raise ValueError("Unsupported vector")
    return tuple(map(int,text.split("/")))

def parse_fields(desc, brief):
    """Only terminal vectors with an explicit coefficient equal to first value.
    Mixed expressions require one unique coefficient/scale match. All displayed
    vectors must exactly correspond in original order to the brief vector list.
    Unsupported context is rejected, not reinterpreted.
    """
    if not isinstance(desc,str) or not isinstance(brief,str):
        raise ValueError("Missing skill fields")
    parsed=[]
    for clause in desc.split("|"):
        m=VECTOR.search(clause)
        if not m:
            continue
        head=clause[:m.start()].strip()
        if "：" not in head:
            raise ValueError("Missing semantic label")
        label,formula=head.split("：",1)
        value=vec(m.group(1))
        units=[u for n,u in TERM.findall(formula) if int(n)==value[0]]
        if len(units)!=1:
            raise ValueError("Ambiguous or unsupported coefficient")
        parsed.append((label,units[0],value))
    if not parsed or [p[2] for p in parsed]!=[vec(v) for v in brief.split("|")]:
        raise ValueError("Displayed and brief vectors differ")
    return parsed

def select_field(parsed, label, unit):
    found=[(u,v) for l,u,v in parsed if l==label and (unit is None or u==unit)]
    if len(found)!=1:
        raise ValueError("Missing or ambiguous semantic field")
    return found[0]

def relation(value, expected):
    if value==expected:
        return "exact"
    if len(expected)==2 and len(value)==3 and value[:2]==expected:
        return "two_value_prefix"
    return "different"

def classify(value, before, after):
    if before==after:
        raise ValueError("No announcement delta")
    a,b=relation(value,before),relation(value,after)
    if a!="different" and b!="different":
        raise ValueError("Ambiguous old/new relationship")
    return "new_"+b if b!="different" else "old_"+a if a!="different" else "different"

def by_name(data):
    out={}
    for k,r in data.items():
        if (not re.fullmatch(r"1\d+",k) or str(r.get("setid"))!="19"
                or str(r.get("heroType"))!="0" or str(r.get("showHeroTag"))!="1"):
            continue
        out.setdefault(r.get("name"),[]).append((k[1:],r))
    return out

def audit(old,new,changes):
    old_by,new_by=by_name(old),by_name(new)
    selected=[]
    for c in changes:
        key=(c["target"],c["attribute"])
        if key not in FIELDS:
            raise ValueError("Unreviewed announcement field")
        label,explicit=FIELDS[key]
        try:
            a,b=old_by.get(key[0],[]),new_by.get(key[0],[])
            if len(a)!=1 or len(b)!=1 or a[0][0]!=b[0][0]:
                raise ValueError("Ambiguous source identity")
            x,y=a[0][1],b[0][1]
            if not x.get("skillName") or x.get("skillName")!=y.get("skillName"):
                raise ValueError("Skill identity changed")
            old_unit,old_value=select_field(parse_fields(x.get("skillValueDesc"),x.get("skillBriefValue")),label,explicit)
            new_unit,new_value=select_field(parse_fields(y.get("skillValueDesc"),y.get("skillBriefValue")),label,explicit)
            if old_unit!=new_unit:
                raise ValueError("Source coefficient changed")
            before,after=vec(c["before"]),vec(c["after"])
            local=c.get("unit")
            unit_status="same" if local==new_unit else "unspecified" if local in ("数值","公告未明确") else "conflict"
            states=(classify(old_value,before,after),classify(new_value,before,after))
            selected.append(dict(key=key,announcement_unit=explicit or "not_stated",
                                 source_unit=new_unit,local_unit_status=unit_status,
                                 states=states,identical_source_value=old_value==new_value))
        except ValueError:
            selected.append(dict(key=key,states=("unknown","unknown")))
    return selected

def same_fields(old,new,fields):
    """Count equality only for matching identity + four explicit key rows."""
    a,b=by_name(old),by_name(new)
    n=equal=0
    for name in {x[0] for x in FIELDS}:
        if len(a.get(name,[]))!=1 or len(b.get(name,[]))!=1:
            continue
        ga,gb=a[name][0][0],b[name][0][0]
        if ga!=gb:
            continue
        for star in "1234":
            x,y=old.get(star+ga),new.get(star+gb)
            if not isinstance(x,dict) or not isinstance(y,dict):
                continue
            if x.get("name")!=name or y.get("name")!=name:
                continue
            n+=1
            equal+=all(k in x and k in y and x[k] is not None and x[k]==y[k] for k in fields)
    return equal,n

def main():
    obj=json.loads(Path("app/src/main/assets/s19_19_2d_balance_overrides_zh_cn.json").read_text(encoding="utf8"))
    if any(obj.get(k)!=v for k,v in {"setId":"19","gamePatch":"19.2d","productId":"jcc_cn","region":"CN"}.items()):
        raise ValueError("Not the pinned announcement scope")
    changes=[c for c in obj["changes"] if c["category"]=="champion"]
    if len(changes)!=14 or {(x["target"],x["attribute"]) for x in changes}!=set(FIELDS):
        raise ValueError("Review changed announcement")
    old,new=fetch("19.19.3"),fetch("19.19.4")
    report=audit(old,new,changes)
    for r in report:
        print("FIELD",r)
    print("OLD_SNAPSHOT",dict(Counter(r["states"][0] for r in report)))
    print("NEW_SNAPSHOT",dict(Counter(r["states"][1] for r in report)))
    print("UNIT_STATUS",dict(Counter(r.get("local_unit_status","unknown") for r in report)))
    print("UNCHANGED_SELECTED",sum(r.get("identical_source_value",False) for r in report),"of",len(report))
    print("ALL_STAR_SKILL_METADATA_EQUAL",same_fields(old,new,("skillName","skillValueDesc","skillBriefValue","skillDesc")))
    print("ALL_STAR_STAT_FIELDS_EQUAL",same_fields(old,new,STAT_FIELDS))
    print("WHOLE_CHESS_DATA_EQUAL",old==new)
    print("RESEARCH_ONLY: two retrieved mutable-version snapshots cannot prove historical update timing or actual client patch")

if __name__=="__main__":
    main()

