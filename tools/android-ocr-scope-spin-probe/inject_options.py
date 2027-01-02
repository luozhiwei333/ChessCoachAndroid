"""Inject only one test hook into the ephemeral source copy; never use in app."""
import hashlib
import os
import sys
from pathlib import Path

path=Path(sys.argv[1]).resolve()
temp=Path(os.environ["RUNNER_TEMP"]).resolve()/"ocr-scope-spin-android-art"
expected=temp/"src/main/java/com/paddle/ocr/engine/ORTSessionManager.kt"
assert path==expected and temp.is_dir(), "Refuse any production or unexpected path"
data=path.read_bytes()
git_blob=hashlib.sha1(f"blob {len(data)}\0".encode()+data).hexdigest()
assert git_blob=="befa4d4a30942127b4ae8a4775f50b1187ec0abf", "Reviewed manager has changed"
needle=b"            setIntraOpNumThreads(config.numThreads)\n"
hook=b"            SpinProbeOptions.configure(this, config.numThreads)\n"
assert data.count(needle)==1 and hook not in data
out=data.replace(needle,needle+hook,1)
assert out.count(hook)==1 and out.replace(hook,b"",1)==data
path.write_bytes(out)
print("ORT_SPIN_TEST_ONLY_INJECTION PASS exact_manager_blob="+git_blob)
