"""Wire contract for synthetic Sigmoid grid fingerprints. No model inputs are exported."""
from dataclasses import dataclass
import re

SIZE = 522240
DENSE_PER_SIGN = 4194304
HEX = re.compile(r"[0-9a-f]{64}")


def manifest():
    yield "coarse", SIZE
    for ix, offset in enumerate(range(0, DENSE_PER_SIGN, SIZE)):
        for sign in ("n", "p"):
            yield f"dense{ix:02d}{sign}", min(SIZE, DENSE_PER_SIGN-offset)


@dataclass(frozen=True)
class Block:
    name: str
    count: int
    negative: int
    high: int
    input_sha: str
    output_sha: str
    range_sha: str

    def wire(self):
        return ":".join(map(str, (self.name,self.count,self.negative,self.high,
                                  self.input_sha,self.output_sha,self.range_sha)))


def parse_report(wire):
    """Strictly require all blocks, in order including the two short final prefixes."""
    lines = wire.split(";")
    expected = list(manifest())
    if len(lines) != len(expected):
        raise ValueError("Wrong block count")
    result = []
    for line, (name,count) in zip(lines, expected):
        parts = line.split(":")
        if len(parts) != 7 or parts[:2] != [name,str(count)]:
            raise ValueError("Wrong block identity or prefix length")
        if not all(re.fullmatch(r"0|[1-9][0-9]*", v) for v in parts[2:4]):
            raise ValueError("Invalid range counts")
        neg, high = map(int,parts[2:4])
        if neg+high > count or not all(HEX.fullmatch(s) for s in parts[4:]):
            raise ValueError("Invalid range counts or SHA256")
        result.append(Block(name,count,neg,high,*parts[4:]))
    return result


def counts(blocks):
    coarse, dense = blocks[0], blocks[1:]
    return coarse.negative,coarse.high,sum(b.negative for b in dense),sum(b.high for b in dense)


def compare(left, right):
    """Reject incomparable inputs before counting equal full-output and range blocks."""
    if [(a.name,a.count,a.input_sha) for a in left] != [
            (b.name,b.count,b.input_sha) for b in right]:
        raise ValueError("Input fingerprint mismatch")
    if len(left) != len(list(manifest())):
        raise ValueError("Incomplete input manifest")
    output_matches = [a.name for a,b in zip(left,right) if a.output_sha==b.output_sha]
    range_matches = [a.name for a,b in zip(left,right) if a.range_sha==b.range_sha]
    # If exact bytes agree, classification and counts must agree.
    for a,b in zip(left,right):
        if a.output_sha==b.output_sha and a.range_sha!=b.range_sha:
            raise ValueError("Output/range fingerprint contradiction")
        if a.range_sha==b.range_sha and (a.negative,a.high)!=(b.negative,b.high):
            raise ValueError("Range fingerprint/count contradiction")
    return {"blocks":len(left),"output_matches":output_matches,"range_matches":range_matches}


def from_log(path):
    rows = []
    for line in path.read_text().splitlines():
        delimiter = "GRID_DIGEST_V1 "
        if delimiter in line:
            rows.append(line.split(delimiter,1)[1])
    return parse_report(";".join(rows))


if __name__ == "__main__":
    from pathlib import Path
    import json
    import sys
    if len(sys.argv)!=3:
        raise SystemExit("Usage: grid_digest.py left.log right.log")
    print(json.dumps(compare(from_log(Path(sys.argv[1])), from_log(Path(sys.argv[2])))))
