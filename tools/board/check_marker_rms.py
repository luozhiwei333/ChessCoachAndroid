"""Local numerical check with synthetic images. Requires NumPy and SciPy."""
if __package__:
    from .audit_masked_markers import errors, region
else:
    from audit_masked_markers import errors, region


def check():
    import numpy as np
    rng = np.random.default_rng(11)
    for n in (24, 21, 18, 16, 14):
        frames = rng.integers(0, 256, (2, 29, 31, 3)).astype(np.float32)
        mask = np.array(region(n), dtype=np.float32)
        ref = frames[0, 2:2+n, 3:3+n].copy()
        result = errors(frames, ref, mask)
        expected = np.empty((2, 30-n, 32-n))
        for i, y, x in np.ndindex(expected.shape):
            diff = frames[i, y:y+n, x:x+n].astype(float) - ref
            expected[i, y, x] = np.sqrt(np.mean(diff[mask == 1] ** 2))
        np.testing.assert_allclose(result, expected, atol=.25, rtol=0)
        print(n, result.size, float(np.max(np.abs(result - expected))))


if __name__ == "__main__":
    check()
