"""Stage model bytes and the exact alphabet for an isolated diagnostic."""
from pathlib import Path
from hashlib import sha256
from zipfile import ZipFile
from base64 import b64encode
import sys
import yaml

pins = {
    'det.onnx': 'd73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e',
    'rec.onnx': '5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634',
    'alphabet.b64': 'f82a9e7f0e9d294123dcbf8bba5829c2c05642bb8d82fdc14b6d276cf5a4c80e'
}
if sys.argv[1] == 'stage':
    root = Path("app/src/main/assets/models")
    out = Path(sys.argv[2])
    out.mkdir()
    chars = yaml.safe_load((root / 'rec/inference.yml').read_bytes())['PostProcess']['character_dict']
    if chars[-1] != ' ':
        chars.append(' ')
    (out / 'alphabet.b64').write_bytes(b''.join(b64encode(c.encode()) + b'\n' for c in chars))
    for model in ('det', 'rec'):
        (out / (model+'.onnx')).write_bytes((root / model / "inference.onnx").read_bytes())
    assert {p.name: sha256(p.read_bytes()).hexdigest() for p in out.iterdir()} == pins
else:
    if sys.argv[1] == 'x86':
        extra = Path(sys.argv[3])
        for name in ('pre.onnx', 'tail.onnx'):
            pins[name] = sha256((extra / name).read_bytes()).hexdigest()
    with ZipFile(sys.argv[2]) as z:
        assert sorted(n for n in z.namelist() if n.startswith('assets/')) == sorted('assets/'+k for k in pins)
        for k, digest in pins.items():
            assert sha256(z.read('assets/'+k)).hexdigest() == digest
        if sys.argv[1] == 'x86':
            so = {'lib/x86_64/libonnxruntime.so':'66032672c3f62a42c6345e5cf3931c88e3cf9443ba104fee5370e8e3f6640ca8',
                  'lib/x86_64/libonnxruntime4j_jni.so':'cc9fc0591222fc5c90a07ef055d7bacde08e62c49a5ec9e629be2c6b535cf94b'}
            assert sorted(n for n in z.namelist() if n.endswith('.so')) == sorted(so)
            assert all(sha256(z.read(k)).hexdigest()==v for k,v in so.items())
        print(sys.argv[1], "APK_ASSETS_OK", len(pins))
