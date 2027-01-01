#!/usr/bin/env python3
"""Only the three frozen JPEG members may be copied to temporary CI assets.
No full video, nested archive extraction, image/text output or new frame search.
"""
import argparse
import hashlib
import json
from pathlib import Path
from zipfile import ZipFile

BASE = Path(__file__).resolve().parent
EXPECTED_ARCHIVE = (40706318, "097fbbea4f3e8b73872258caacfded5fba4c038f1507e49f51bb12e420931edc")
# Fixed whitelist independently duplicated from review metadata.
EXPECTED = (
    ("t0397/frame-05.jpg", "frame0.jpg", 260667, "cf7f210b66df3aefcea43731483d861d9fc71b9a20a9636871c82ed80902a0a2"),
    ("t0983/frame-05.jpg", "frame1.jpg", 273642, "e1424a305c834face8ac711b3d8e16855a31ececc746fefe807aa7405cbdab82"),
    ("t0397/frame-13.jpg", "frame2.jpg", 280187, "bc3f1da52093ada0d074ed7beb2f5390b51689295021efd0a4cebb537e6586c2"),
)

def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()

def main(path, output):
    metadata = json.loads((BASE / "frames.json").read_text(encoding="utf8"))
    assert metadata["archive"]["id"] == 18359981046
    assert (metadata["archive"]["size_bytes"], metadata["archive"]["sha256"]) == EXPECTED_ARCHIVE
    assert tuple((f["member"], f["file"], f["size_bytes"], f["sha256"]) for f in metadata["frames"]) == EXPECTED
    if (path.stat().st_size, digest(path)) != EXPECTED_ARCHIVE:
        raise RuntimeError("Pinned archive mismatch")
    if output is not None:
        output = output.resolve()
        repo = BASE.parent.parent
        if output.is_relative_to(repo):
            raise RuntimeError("Raw assets must not be materialized inside repository")
        output.mkdir(parents=True, exist_ok=True)
        if any(output.iterdir()):
            raise RuntimeError("Expected empty temporary frame directory")
    selected = []
    with ZipFile(path) as z:
        names = [x.filename for x in z.infolist()]
        if len(names) != len(set(names)):
            raise RuntimeError("Duplicate archive member")
        for member, filename, size, sha in EXPECTED:
            info = z.getinfo(member)
            if info.is_dir() or info.file_size != size:
                raise RuntimeError("Frozen member size mismatch")
            data = z.read(info)
            if len(data) != size or hashlib.sha256(data).hexdigest() != sha or data[:2] != b"\xff\xd8":
                raise RuntimeError("Frozen member SHA/type mismatch")
            selected.append((filename, data))
    assert sum(len(data) for _, data in selected) == 814496
    if output is not None:
        for filename, data in selected:
            with (output / filename).open("xb") as stream:
                stream.write(data)
        assert {p.name for p in output.iterdir()} == {filename for filename, _ in selected}
    print("FULL_OCR_FRAME_MEMBERS_VERIFIED count=3 bytes=814496 materialized=" + ("yes" if output is not None else "no"))

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("archive", type=Path)
    parser.add_argument("--output", type=Path, help="empty temporary CI assets folder outside repository")
    args = parser.parse_args()
    main(args.archive, args.output)
