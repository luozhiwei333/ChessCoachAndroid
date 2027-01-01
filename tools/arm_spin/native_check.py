"""Compare pinned ARM64 binaries from the two AARs and the independent diagnostic."""
from hashlib import sha256
from pathlib import Path
from struct import unpack_from
from zipfile import ZipFile
import sys

# Independently extracted from Android artifact 18414168664.
ORT = {
    "libonnxruntime.so": (17908496, "11ef853b751532dc827bd7799f557f9495e2ee7523b9b355753fc0344576bd5e", 16384),
    "libonnxruntime4j_jni.so": (100632, "f657216254a2f88fcbd89c5e73a2f7ae5a8145d092f8700951aedba8e4a60ef2", 16384),
}
CV = {
    "libopencv_java4.so": (17189512, "82ac6774835e26fbaba896bf2f6f61e81200dfdb5fe55a53e43b54241de41a0a", 4096),
    "libc++_shared.so": (6238016, "546b32b0e19e6872f42238d751ad9a6f0f73ee55562ce1ffb394df9892ddcb4a", 4096),
}


def load_alignment(buf):
    if len(buf) < 64 or buf[:6] != b"\x7fELF\x02\x01" or unpack_from("<HH", buf, 16) != (3, 183):
        raise ValueError("expected AArch64 shared object")
    offset = unpack_from("<Q", buf, 32)[0]
    size, count = unpack_from("<HH", buf, 54)
    if size != 56 or offset < 64 or offset + count * size > len(buf):
        raise ValueError("program headers")
    loads = []
    for i in range(count):
        kind, _, pos, addr, _, stored, memory, align = unpack_from("<II6Q", buf, offset + i * size)
        if kind == 1:
            if not align or align & (align - 1) or (pos - addr) % align or stored > memory or pos + stored > len(buf):
                raise ValueError("invalid PT_LOAD")
            loads.append(align)
    if not loads:
        raise ValueError("no PT_LOAD")
    return min(loads)


def verify(path, expected, apk=False):
    prefix = ("lib" if apk else "jni") + "/arm64-v8a/"
    with ZipFile(path) as z:
        names = [n for n in z.namelist() if n.endswith(".so") and (apk or n.startswith(prefix))]
        if sorted(names) != sorted(prefix + n for n in expected):
            raise ValueError("unexpected or duplicated libraries")
        for name, pin in expected.items():
            buf = z.read(prefix + name)
            record = len(buf), sha256(buf).hexdigest(), load_alignment(buf)
            if record != pin:
                raise ValueError((name, record))
            print(name, *record)


if __name__ == "__main__":
    folder = Path(sys.argv[1])
    verify(folder / "ort.aar", ORT)
    verify(folder / "opencv.aar", CV)
    if len(sys.argv) == 3:
        verify(sys.argv[2], ORT, apk=True)
