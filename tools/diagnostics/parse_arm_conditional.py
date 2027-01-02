"""Strictly validate one anonymous synthetic ARM report, not hardware identity proof."""
import re
import sys

LINE=re.compile(
    r"ARM_CONDITIONAL_V1 abi=arm64-v8a sdk=(\d{2,3}) elements=522240 "
    r"old_neg=(\d+) old_high=(\d+) candidate_out=(\d+) split_diff=(\d+) "
    r"candidate_split_diff=(\d+) valid_diff=(\d+) invalid_unchanged=(\d+) changed=(\d+) "
    r"mask020_diff=(\d+) numeric045_diff=(\d+) "
    r"(SYNTHETIC_CONDITIONAL_PARITY_ONLY|HYPOTHESIS_REJECTED) "
    r"(ORIGINAL_RANGE_REJECTED|ORIGINAL_SAMPLE_IN_RANGE) NO_DEPLOYMENT")


def parse(line):
    if "\n" in line or "\r" in line:
        raise ValueError("Expected a single completed report")
    m=LINE.fullmatch(line)
    if not m:
        raise ValueError("Incomplete or unrecognized report")
    sdk,neg,high,out,split,candsplit,valid,unchanged,changed,mask,num=map(int,m.groups()[:11])
    size=522240
    if not 35<=sdk<=99 or not all(0<=v<=size for v in
            (neg,high,out,split,candsplit,valid,unchanged,changed,mask,num)):
        raise ValueError("Invalid counts or SDK")
    if neg+high>size or valid>size-neg-high or unchanged>neg+high or changed!=valid+neg+high-unchanged:
        raise ValueError("Inconsistent counts")
    # An unchanged invalid float remains invalid; every other candidate
    # invalid float or classification change requires a changed raw bit pattern.
    if not unchanged<=out<=unchanged+changed or mask>changed or num>changed:
        raise ValueError("Impossible candidate or threshold counts")
    bad=any((out,split,candsplit,valid,unchanged,mask,num))
    if m[12]!=("HYPOTHESIS_REJECTED" if bad else "SYNTHETIC_CONDITIONAL_PARITY_ONLY"):
        raise ValueError("Contradictory candidate verdict")
    if m[13]!=("ORIGINAL_RANGE_REJECTED" if neg+high else "ORIGINAL_SAMPLE_IN_RANGE"):
        raise ValueError("Contradictory original verdict")
    return {"sdk":sdk,"original_out":neg+high,"candidate_out":out,"valid_diff":valid,
            "split_diff":split,"candidate_split_diff":candsplit,"hypothesis_rejected":bad,
            "original_rejected":bool(neg+high),"scope":"reported_synthetic_measurement_only"}


if __name__=="__main__":
    import json
    print(json.dumps(parse(sys.stdin.read().strip())))
