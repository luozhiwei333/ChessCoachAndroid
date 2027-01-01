import hashlib
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from tools.board import extract_battle_outcome_window as extractor


class OutcomeWindowExtractionTest(unittest.TestCase):
    def test_fixed_inclusive_38_samples(self):
        seconds = extractor.sample_seconds()
        self.assertEqual(tuple(range(611,649)), seconds)
        self.assertEqual(38, len(seconds))

    def test_wrong_source_rejected_before_any_extraction(self):
        with TemporaryDirectory() as temp:
            source = Path(temp) / "wrong.mp4"
            source.write_bytes(b"not the pinned source")
            out = Path(temp) / "out"
            with patch.object(extractor.subprocess, "run") as run:
                with self.assertRaises(ValueError):
                    extractor.extract(source, out)
                run.assert_not_called()
            self.assertFalse(out.exists())

    def test_wrong_digest_at_expected_size_is_rejected(self):
        with TemporaryDirectory() as temp:
            source = Path(temp) / "wrong.mp4"
            source.write_bytes(b"x")
            # Mock expected size only; exercise real digest mismatch.
            with patch.object(extractor, "SOURCE_BYTES", 1):
                with self.assertRaises(ValueError):
                    extractor.verify_source(source)

    def _write_frame(self, args, *, check, timeout):
        self.assertTrue(check)
        self.assertEqual(60, timeout)
        self.assertEqual("0:v:0", args[args.index("-map")+1])
        for flag in ("-an", "-sn", "-dn"):
            self.assertIn(flag, args)
        self.assertNotIn("-vf", args)
        self.assertEqual("1", args[args.index("-frames:v")+1])
        second = int(args[args.index("-ss")+1])
        path = Path(args[-1])
        path.write_bytes(f"synthetic-{second}".encode("ascii"))

    def test_manifest_covers_exact_frame_bytes_and_keeps_outcome_unknown(self):
        with TemporaryDirectory() as temp:
            source, out = Path(temp)/"dummy.mp4", Path(temp)/"out"
            with patch.object(extractor, "verify_source") as verify, \
                 patch.object(extractor.subprocess, "run", side_effect=self._write_frame) as run, \
                 patch.object(extractor.subprocess, "check_output",
                              return_value=b'{"streams":[{"width":1600,"height":720}]}'):
                extractor.extract(source, out)
            verify.assert_called_once_with(source)
            self.assertEqual(38,run.call_count)
            index = json.loads((out/"frame-index.json").read_text())
            self.assertEqual(extractor.SOURCE,index["sourceSha256"])
            self.assertEqual(extractor.SOURCE_BYTES,index["sourceBytes"])
            self.assertEqual(1,index["sampleHz"])
            self.assertIsNone(index["window"]["round_outcome"])
            self.assertIsNone(index["window"]["formation_identity"])
            self.assertEqual("PENDING_MANUAL_REVIEW",index["window"]["explicit_result_review"])
            self.assertEqual(list(range(611,649)),[entry["approx_source_second"] for entry in index["frames"]])
            for entry in index["frames"]:
                raw = (out/entry["file"]).read_bytes()
                self.assertEqual(len(raw),entry["bytes"])
                self.assertEqual(hashlib.sha256(raw).hexdigest(),entry["sha256"])

    def test_missing_frame_or_wrong_dimensions_fail_without_manifest(self):
        for missing in (True,False):
            with self.subTest(missing=missing), TemporaryDirectory() as temp:
                source, out = Path(temp)/"dummy.mp4", Path(temp)/"out"
                write = (lambda *args, **kwargs: None) if missing else self._write_frame
                with patch.object(extractor,"verify_source"), \
                     patch.object(extractor.subprocess,"run",side_effect=write), \
                     patch.object(extractor.subprocess,"check_output",
                                  return_value=b'{"streams":[{"width":1280,"height":576}]}'):
                    with self.assertRaises(RuntimeError):
                        extractor.extract(source,out)
                self.assertFalse((out/"frame-index.json").exists())
