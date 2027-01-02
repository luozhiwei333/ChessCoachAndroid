"""Fixed-recording, retrospective evidence audit. Never a training label or feature."""
from collections import Counter
from hashlib import sha256
from pathlib import Path
import sys
from zipfile import ZipFile

DIGEST = "a36bba64ba0172ea3f7df6162a4aa6170f64515044d26996aa306d898893afc2"
# Manual 1 Hz review. Key = existing s. Columns: stage seen at c+2, pre second,
# yellow-ring HP before, later preparation second, HP there, badge count before
# (at s and c) and after (at later preparation). Signs are NOT recorded here.
REVIEW = {
    190: ("2-1",195,100,253,100,0,1),
    261: ("2-2",261,100,325,100,1,2),
    333: ("2-3",338,100,418,95,2,1),
    426: ("2-5",430,95,485,95,1,1),
    493: ("2-6",498,95,549,95,1,2),
    606: ("3-1",611,95,691,86,2,1),
    699: ("3-2",704,86,758,86,1,1),
    766: ("3-3",771,86,855,86,1,2),
    863: ("3-5",867,86,924,75,2,1),
    932: ("3-6",937,75,993,75,1,1),
    1047: ("4-1",1040,75,1138,75,1,2),
    1146: ("4-2",1151,75,1211,63,2,1),
    1219: ("4-3",1211,63,1314,63,1,1),
    1318: ("4-5",1323,63,1363,63,1,2),
    1387: ("4-6",1392,63,1446,63,2,3),
    1504: ("5-1",1493,63,1564,63,3,4),
    1574: ("5-2",1579,63,1637,63,4,5),
    1645: ("5-3",1650,63,1724,63,5,6),
    1732: ("5-5",1737,63,1795,63,6,7),
    1803: ("5-6",1807,63,1862,63,7,8),
}
# Second pair from each reviewed x-7 preparation. No x-4 or x-7 player marker.
RECHECK = {"2":551, "3":991, "4":1448, "5":1851}
SLOTS = {"1":272, "2":290, "3":307, "5":343, "6":361}


def mean(image, box):
    x0, y0, x1, y1 = box
    patch = [image.getpixel((x, y)) for y in range(y0, y1) for x in range(x0, x1)]
    return tuple(sum(ch)/len(ch) for ch in zip(*patch))


def history(image, x):
    def colour(cx):
        r, g, b = mean(image, (cx-1,13,cx+2,16))
        return (g+b)/2 - r
    # A sliding cyan timer can mimic a whole row of marks, including slot 4.
    if abs(colour(325)) > 24:
        return None
    delta = colour(x)
    return "cyan" if delta > 30 else "red" if delta < -30 else None


def badge(image):
    r, g, b = mean(image, (590,225,606,233))
    if not 60 <= max(r,g,b) <= 115:
        return None
    return "orange" if r-b > 40 else "blue" if r-b < -20 else None


def direction(marks, badges, prior, before_hp, after_hp, old_count, count):
    """Require all three observations. Equal HP alone never implies victory."""
    if len(marks) != 4 or len(badges) != 2:
        return "UNKNOWN"
    if any(type(v) is not int or not 0 <= v <= 100
           for v in (before_hp, after_hp, old_count, count)):
        return "UNKNOWN"
    if len(prior) != 2 or len(set(prior)) != 1:
        return "UNKNOWN"
    if old_count == 0:
        if prior[0] is not None or count != 1:
            return "UNKNOWN"
    elif prior[0] not in ("orange", "blue"):
        return "UNKNOWN"
    elif count != (old_count + 1 if prior[0] == badges[0] else 1):
        return "UNKNOWN"
    if set(marks) == {"cyan"} and set(badges) == {"orange"} and after_hp == before_hp:
        return "WEAK_WIN"
    if set(marks) == {"red"} and set(badges) == {"blue"} and after_hp < before_hp:
        return "WEAK_LOSS"
    return "UNKNOWN"


def evidence(window, windows, read):
    s, c, e = window
    if s not in REVIEW:
        return "UNKNOWN"
    stage, before, hp, later, hp2, old_count, count = REVIEW[s]
    major, minor = stage.split("-")
    check = RECHECK[major]
    if (not c-17 <= before < c < e < later-1 or check <= e
            or any(other != window and other[0] <= later+1 and other[2]+4 >= before
                   for other in windows)):
        return "UNKNOWN"
    times = (later, later+1, check, check+1)
    if len(set(times)) != 4:
        return "UNKNOWN"
    marks = [history(read(t), SLOTS[minor]) for t in times]
    badges = [badge(read(t)) for t in (later-1, later)]
    prior = [badge(read(t)) for t in (s, c)]
    return direction(marks, badges, prior, hp, hp2, old_count, count)


def replay(archive):
    from PIL import Image
    from audit_battle_outcome_metadata import load_inputs
    windows, _ = load_inputs()
    if sha256(archive.read_bytes()).hexdigest() != DIGEST:
        raise ValueError("Expected pinned 1 Hz archive")
    if list(REVIEW) != [w[0] for w in windows[:20]]:
        raise ValueError("Unexpected window order")
    results = {}
    with ZipFile(archive) as z:
        cached = {}
        def read(t):
            if t not in cached:
                r, col = divmod(t%16, 4)
                with z.open(f"sheets/dense-{t//16+1:03}.jpg") as f, Image.open(f) as sheet:
                    if sheet.size != (2560,1520):
                        raise ValueError("Unexpected contact sheet")
                    x, y = col*640, r*380
                    cached[t] = sheet.crop((x,y,x+640,y+288)).convert("RGB")
            return cached[t]
        for window in windows:
            s = window[0]
            results[s] = evidence(window, windows, read)
            print(s, REVIEW[s][0] if s in REVIEW else "-", results[s], "outcome=UNKNOWN")
        if history(read(1456), 290) is not None or badge(read(1315)) is not None:
            raise ValueError("Negative control accepted")
    print("REVIEW_ONLY", dict(Counter(results.values())), "trainable=0")
    return results


if __name__ == "__main__":
    replay(Path(sys.argv[1]))
