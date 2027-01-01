"""Audit official public JCC battle-data metadata without retaining game assets.
Only low-volume public GET, no sign-in, no images, no raw data committed.
The data-version string is NOT automatically equated to game patch 19.2d.
"""
from collections import Counter
from datetime import date
from hashlib import sha256
import json
import math
from pathlib import Path
import re
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urljoin,urlparse
from urllib.request import Request,urlopen

CONFIG="https://jcc.qq.com/data-js/basicConfig.js"
BASE="https://game.gtimg.cn/images/lol/act/jkzlk/js/"
INDEX=BASE+"config/versiondataconfig.js"
STAT_FIELDS=("initHP","initAttackDamage","attackRange","attackSpeed","armor","magicResist","initMP","maxMP","criticalStrikeChance")
SKILL_FIELDS=("skillName","skillDesc","skillValueDesc")
MAX_BYTES=25*1024*1024

def allowed(url):
    t=urlparse(url)
    return t.scheme=="https" and not t.username and not t.password and (
        (t.netloc=="jcc.qq.com" and t.path=="/data-js/basicConfig.js") or
        (t.netloc=="game.gtimg.cn" and t.path.startswith("/images/lol/act/jkzlk/js/")))

def get(url, expected_digest=None):
    if not allowed(url):raise RuntimeError("Unexpected URL scope")
    req=Request(url,headers={"Referer":"https://jcc.qq.com/","User-Agent":"JCC research metadata audit"})
    for attempt in range(2):
        try:
            with urlopen(req,timeout=25) as f:
                if not allowed(f.geturl()):raise RuntimeError("Unexpected redirect")
                data=f.read(MAX_BYTES+1)
            break
        except HTTPError:
            raise  # Do not retry denied/missing HTTP endpoints.
        except (URLError,TimeoutError) as exc:
            if attempt:raise
            print("TRANSIENT_PUBLIC_FETCH_RETRY",url,type(exc).__name__,flush=True)
            time.sleep(3)
    if len(data)>MAX_BYTES:raise RuntimeError("Public metadata response too large")
    print("SOURCE",url,"bytes",len(data),"sha256",sha256(data).hexdigest())
    if expected_digest and sha256(data).hexdigest() != expected_digest:
        raise RuntimeError("Source drift: review snapshot before comparing fields")
    return data.decode("utf-8-sig")

def norm_season(x):return str(x).strip().upper().lstrip("S")

def date_value(x):
    try:return date.fromisoformat(str(x))
    except ValueError:return None

def numeric(x):
    try:return not isinstance(x,bool) and math.isfinite(float(x)) and float(x)>=0
    except (TypeError,ValueError):return False

def audit_hero(record,expected_names,patch_changes=None):
    mode=str(record.get("mode"))
    path=record.get("herourl")
    if not isinstance(path,str) or not path:raise RuntimeError("No public hero data path")
    url=urljoin(BASE,path.lstrip("/"))
    hero=json.loads(get(url, record.get("sha256")))
    if str(hero.get("setId"))!=mode or not isinstance(hero.get("data"),dict):
        raise RuntimeError("Hero mode mismatch or unexpected structure")
    groups={}
    for origin,value in hero["data"].items():
        if not isinstance(value,dict) or str(value.get("setid"))!=mode:continue
        key=str(value.get("$same_id") or str(origin)[1:])
        star=str(value.get("$star") or str(origin)[:1])
        if not star.isdigit():continue
        groups.setdefault(key,[]).append((int(star),value))
    bases=[]
    allstar=[]
    for rows in groups.values():
        rows.sort(key=lambda item:item[0])
        item=rows[0][1]
        if str(item.get("heroType"))=="0" and str(item.get("showHeroTag"))=="1":
            if not item.get("name"):continue
            bases.append(item)
            allstar+=rows
    if record.get("sha256"):
        print("STAR_EXPLICIT_PRESENT", sum("$star" in x for _, x in allstar),
              "derived_or_explicit_histogram", dict(Counter(k for k, _ in allstar)))
        print("ROW_EVIDENCE", row_evidence(groups, ANNOUNCED))
    names={str(x["name"]) for x in bases}
    stat_coverage={k:sum(numeric(x.get(k)) for x in bases) for k in STAT_FIELDS}
    star_coverage={k:sum(numeric(x.get(k)) for _,x in allstar) for k in STAT_FIELDS}
    skill_coverage={k:sum(bool(x.get(k)) for x in bases) for k in SKILL_FIELDS}
    print("HERO_SCOPE",mode,record.get("version"),"base_entities",len(bases),"unique_names",len(names),
        "catalog_overlap",len(names&expected_names),"catalog_count",len(expected_names),"star_rows",len(allstar))
    print("FIELD_COVERAGE",mode,"base_numeric",stat_coverage,"star_numeric",star_coverage,"skill_present",skill_coverage)
    print("PATCH_LINKAGE",mode,"official_data_version_only_not_verified_as_19.2d")
    if patch_changes is not None:
        values={}
        for item in bases:
            values.setdefault(str(item["name"]),set()).add(str(item.get("skillValueDesc") or ""))
        checks=Counter()
        for change in patch_changes:
            entries=values.get(change["target"],set())
            if len(entries)!=1:
                checks["unknown_or_ambiguous_target"]+=1
                continue
            val="".join(next(iter(entries)).split())
            before="".join(change["before"].split())
            after="".join(change["after"].split())
            def present(expected):
                return re.search(r"(?<![0-9/])"+re.escape(expected)+r"(?![0-9/])",val) is not None
            old,new=present(before),present(after)
            checks["both" if old and new else "after_only" if new else "before_only" if old else "neither"]+=1
        print("OFFICIAL_PATCH_VALUE_CROSSCHECK",mode,record.get("version"),dict(checks),
            "token_presence_not_attribute_semantics",len(patch_changes))
    # No names, skill text, individual values or image URL exported.
    return bases

def main(asof,default_only=False):
    try:cfg=get(CONFIG)
    except (OSError,RuntimeError,UnicodeError) as exc:
        print("DEFAULT_CONFIG_UNAVAILABLE",type(exc).__name__)
        cfg=""
    def var(name):
        m=re.search(r"\bvar\s+"+name+r"\s*=\s*['\"]([^'\"]+)",cfg)
        return m.group(1) if m else "unknown"
    print("OFFICIAL_DEFAULT",var("mode"),var("season"))
    history_keys=sorted(set(re.findall(r"[\'\"](\d+_S19)[\'\"]\s*:",cfg,re.I)))
    print("S19_CONFIG_KEYS",history_keys)
    records=json.loads(get(INDEX))
    if not isinstance(records,list):raise RuntimeError("Unexpected public version index")
    if default_only:
        mode,season=var("mode"),norm_season(var("season"))
        if mode=="unknown" or season=="UNKNOWN":
            raise RuntimeError("Default mode/season not verified")
        matches=[]
        for r in records:
            if not isinstance(r,dict) or str(r.get("mode"))!=mode or norm_season(r.get("season"))!=season:continue
            dt=date_value(r.get("version_start_time"))
            print("DEFAULT_INDEX",mode,season,r.get("version"),str(dt))
            if dt is not None and dt<=asof:matches.append((dt,r))
        if not matches:
            print("NO_DEFAULT_VERSION_CANDIDATE")
            return
        changes=[r for r in json.loads(Path("app/src/main/assets/s19_19_2d_balance_overrides_zh_cn.json").read_text(encoding="utf8"))["changes"] if r["category"]=="champion"]
        expected={x["name"] for x in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
        # Two latest indexed versions are comparison candidates ONLY;
        # date and a token crosscheck cannot alone prove live patch semantics.
        for dt,r in sorted(matches,key=lambda x:(x[0],str(x[1].get("version"))),reverse=True)[:2]:
            print("DEFAULT_CROSS_SCOPE_ONLY",mode,season,r.get("version"),str(dt))
            audit_hero(r,expected,changes)
        return
    selected=[]
    for r in records:
        if not isinstance(r,dict) or norm_season(r.get("season"))!="19":continue
        dt=date_value(r.get("version_start_time"))
        print("S19_INDEX",str(r.get("mode")),str(r.get("version")),str(dt))
        if dt is not None and dt<=asof:selected.append((dt,r))
    candidates={}
    for dt,r in sorted(selected,key=lambda x:(x[0],str(x[1].get("version")))):
        mode=str(r.get("mode"))
        if mode in candidates and candidates[mode][0]==dt:
            # Ambiguous same-day hotfix: skip that mode for now instead of guessing.
            candidates[mode]=(dt,None)
        else:candidates[mode]=(dt,r)
    if not candidates:
        print("NO_S19_DATA_INDEX")
        return
    if len(candidates)>3:
        print("AMBIGUOUS_MODES_METADATA_ONLY",len(candidates))
        return
    expected={x["name"] for x in json.loads(Path("app/src/main/assets/s19_champions_zh_cn.json").read_text(encoding="utf8"))["data"]}
    for mode,(dt,r) in candidates.items():
        if r is None:
            print("SAME_DAY_AMBIGUOUS",mode,str(dt));continue
        audit_hero(r,expected)

# The index was read on 2027-01-01 (job 164483423949). Keep this comparison
# independent of a mutable landing page. Neither version is a client patch ID.
def compare_vectors(old_rows, new_rows, changes):
    def index(rows):
        by_name = {}
        for row in rows:
            by_name.setdefault(row["name"], []).append(row)
        return by_name

    def occurs(value, vector):
        if not isinstance(value, str) or not re.fullmatch(r"\d+(?:/\d+)+", vector):
            return False
        text = re.sub(r"\s+", "", value)
        return bool(re.search(r"(?<![\d./-])" + re.escape(vector) + r"(?![\d./])", text))

    old, new = index(old_rows), index(new_rows)
    result = []
    for change in changes:
        a, b = old.get(change["target"], []), new.get(change["target"], [])
        if len(a) != 1 or len(b) != 1:
            result.append("ambiguous")
            continue
        x, y = a[0], b[0]
        if not x.get("skillName") or x["skillName"] != y.get("skillName"):
            result.append("skill_unknown_or_changed")
            continue
        before, after = change["before"], change["after"]
        u, v = x.get("skillValueDesc"), y.get("skillValueDesc")
        if (occurs(u, before) and not occurs(u, after)
                and occurs(v, after) and not occurs(v, before)):
            result.append("transition")
        else:
            result.append("unresolved")
    return result

def diagnose(rows, expected, changes):
    names = Counter(x["name"] for x in rows)
    # Only report indices into the local catalogue, never raw JS or skill text.
    absent = [i for i, n in enumerate(sorted(expected), 1) if n not in names]
    variant = sum(names[n.split("（")[0]] == 2 for n in expected - set(names) if "（" in n)
    print("ROSTER_CHECK absent_sorted_1based", absent, "variant_candidates", variant,
          "duplicate_groups", sum(c > 1 for c in names.values()))
    for i, c in enumerate(changes, 1):
        matches = [r for r in rows if r["name"] == c["target"]]
        if len(matches) != 1:
            print("VECTOR_SCOPE", i, "ambiguous")
            continue
        value = matches[0].get("skillValueDesc")
        if not isinstance(value, str):
            print("VECTOR_SCOPE", i, "non_text")
            continue
        vectors = re.findall(r"(?<![\d./-])\d+(?:/\d+)+(?![\d./])", "".join(value.split()))
        def kind(key):
            v = c[key]
            if v in vectors:
                return "exact"
            if any(x.startswith(v + "/") for x in vectors):
                return "prefix_only"
            return "missing"
        print("VECTOR_SCOPE", i, kind("before"), kind("after"))
    # Basic schema sanity only. Do not infer damage or timing units.
    sane = sum(all(numeric(x.get(k)) for k in STAT_FIELDS) and
               all(float(x[k]) > 0 for k in STAT_FIELDS[:4]) and
               float(x["initMP"]) <= float(x["maxMP"]) for x in rows)
    print("POSITIVE_HP_AD_RANGE_AS_AND_MP_ORDER", sane, "of", len(rows))

# Dated facts from official CN hero adjustment sections. Offline comparison
# only. Do not assume these historical values are the current client state.
# https://weibo.com/ttarticle/p/show?id=2309405374286075658742
# https://weibo.com/ttarticle/p/show?id=2309405376824011522574
ANNOUNCED = (
    ("19.1a", "李青", "initHP", 1300),
    ("19.1a", "莫德凯撒", "initHP", 1250),
    ("19.1a", "厄斐琉斯", "initMP", 50),
    ("19.1a", "厄斐琉斯", "maxMP", 180),
    ("19.1a", "娑娜", "maxMP", 240),
    ("19.2", "韦鲁斯", "initMP", 30),
    ("19.2", "韦鲁斯", "maxMP", 65),
    ("19.2", "蒙多医生", "armor", 65),
    ("19.2", "蒙多医生", "magicResist", 65),
    ("19.2", "厄斐琉斯", "initAttackDamage", 65),
)

def row_evidence(groups, references):
    """Separate structural row evidence from verified star labels.
    A numeric key prefix is not proof that the row is a particular star.
    """
    result = []
    for _, name, field, expected in references:
        matching = [rows for rows in groups.values() if rows and
                    rows[0][1].get("name") == name and
                    str(rows[0][1].get("heroType")) == "0" and
                    str(rows[0][1].get("showHeroTag")) == "1"]
        if len(matching) != 1:
            result.append("ambiguous")
            continue
        rows = sorted(matching[0], key=lambda pair: pair[0])
        keys = [k for k, _ in rows]
        if (keys not in ([0, 1, 2, 3], [1, 2, 3, 4]) or
                any(r.get("name") != name or not numeric(r.get(field)) for _, r in rows)):
            result.append("incomplete")
            continue
        hits = [float(r[field]) == expected for _, r in rows]
        result.append("all_rows" if all(hits) else "lowest_only" if hits == [True, False, False, False]
                      else "some_rows" if any(hits) else "none")
    return result

def stat_check(rows, references=ANNOUNCED):
    checks = []
    for patch, name, field, value in references:
        matches = [r for r in rows if r.get("name") == name]
        status = "missing_or_ambiguous"
        if len(matches) == 1:
            row = matches[0]
            if str(row.get("$star")) != "1":
                status = "unverified_star"
            elif numeric(row.get(field)):
                status = "match" if float(row[field]) == value else "different"
            else:
                status = "non_numeric"
        checks.append(status)
    return checks

def report_stats(rows, expected):
    checks = stat_check(rows)
    print("DATED_FIELDS", dict(Counter(checks)), "nonmatching_1based",
          [i+1 for i, result in enumerate(checks) if result != "match"])
    for i, row in enumerate(rows):
        if not all(numeric(row.get(k)) for k in STAT_FIELDS):
            print("INCOMPLETE_ROW", i+1)
            continue
        issues = [k for k in STAT_FIELDS[:4] if float(row[k]) <= 0]
        if float(row["initMP"]) > float(row["maxMP"]):
            issues.append("mp_order")
        if issues:
            local = sorted(expected)
            print("STAT_EXCEPTION_LOCAL_INDEX", local.index(row["name"])+1
                  if row["name"] in local else "unknown", issues)
    # Distinguish evidence of two variants from a valid ID mapping.
    variants = [r for r in rows if r["name"] == "阿卡丽"]
    skills = {x.get("skillName") for x in variants if x.get("skillName")}
    print("AKALI_VARIANTS", len(variants), "distinct_skills", len(skills),
          "no_automatic_mapping")

def pinned_pair(single=False):
    root = Path("app/src/main/assets")
    def data(name):
        obj = json.loads((root/name).read_text(encoding="utf8"))
        if any(obj.get(k) != v for k, v in dict(setId="19", productId="jcc_cn",
                region="CN", gamePatch="19.2d", locale="zh_CN").items()):
            raise ValueError("Local scope changed")
        return obj
    expected = {x["name"] for x in data("s19_champions_zh_cn.json")["data"]}
    changes = [c for c in data("s19_19_2d_balance_overrides_zh_cn.json")["changes"]
               if c["category"] == "champion"]
    if len(expected) != 94 or len(changes) != 14:
        raise ValueError("Review changed reference set")
    print("RESEARCH_ONLY mode19/S20; no import, no inferred season mapping")
    versions = {}
    candidates = ("19.19.4",) if single else ("19.19.4", "19.19.3")
    for ver in candidates:
        path = f"19/{ver}-S20/chess.js"
        record = {"mode": "19", "version": ver, "herourl": path}
        if single:
            record["sha256"] = "a607afc6f35917492e39f48be48a77ae3a1457e9a86142fd0f1f155d13250058"
        try:
            versions[ver] = audit_hero(record, expected, changes)
            diagnose(versions[ver], expected, changes)
        except (OSError, RuntimeError, ValueError) as exc:
            print("MISSING_VERSION", ver, type(exc).__name__, flush=True)
    if single:
        if not versions:
            raise RuntimeError("Snapshot unavailable or changed")
        report_stats(versions["19.19.4"], expected)
        return
    if len(versions) != 2:
        raise RuntimeError("Comparison incomplete")
    results = compare_vectors(versions["19.19.3"], versions["19.19.4"], changes)
    print("PAIRED_VECTOR_EVIDENCE", dict(Counter(results)),
          "unresolved_ordinals", [i+1 for i, v in enumerate(results) if v != "transition"])
    print("NO_ATTRIBUTE_OR_GAME_VERSION_INFERENCE")

if __name__ == "__main__":
    if sys.argv[1:] == ["--snapshot-stats"]:
        pinned_pair(single=True)
    elif sys.argv[1:] == ["--pinned-pair"]:
        pinned_pair()
    else:
        main(date.fromisoformat(sys.argv[1]), "--default-crosscheck" in sys.argv[2:])
