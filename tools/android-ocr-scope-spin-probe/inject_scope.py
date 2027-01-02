"""Narrow test-only whole-group hook injection for the exact temporary OCREngine copy."""
import hashlib
import os
import sys
from pathlib import Path
path=Path(sys.argv[1]).resolve()
temp=Path(os.environ["RUNNER_TEMP"]).resolve()/"ocr-scope-spin-android-art"
assert path==temp/"src/main/java/com/paddle/ocr/engine/OCREngine.kt" and temp.is_dir()
data=path.read_bytes()
sha=hashlib.sha1(f"blob {len(data)}\0".encode()+data).hexdigest()
assert sha=="cc705eb0a5e9236460648193a9e179b47f4b3424","Reviewed engine changed"
replacements=[
(b"                    for (group in groups) {\n",
 b"""                    for (group in groups) {
                        if (!WholeScopeProbe.current().plan(group.map { batchBoxIndices[it] },
                            group.map { batchCrops[it] }, sortedBoxes)) continue
"""),
(b"                        recInputShapes.add(batchResult.inputShape)\n",
 b"""                        recInputShapes.add(batchResult.inputShape)
                        WholeScopeProbe.current().executed(batchResult.inputShape)
"""),
(b"                            if (confidence >= config.recScoreThresh) {\n",
 b"""                            WholeScopeProbe.current().row(boxIdx,sortedBoxes[boxIdx],text,confidence)
                            if (confidence >= config.recScoreThresh && WholeScopeProbe.current().include(boxIdx)) {
"""),
]
out=data
for before,after in replacements:
    assert out.count(before)==1
    out=out.replace(before,after,1)
reversed_out=out
for before,after in reversed(replacements):
    assert reversed_out.count(after)==1
    reversed_out=reversed_out.replace(after,before,1)
assert reversed_out==data
path.write_bytes(out)
print("WHOLE_SCOPE_TEST_ONLY_INJECTION PASS exact_engine_blob="+sha)
