import tempfile
import unittest
from pathlib import Path

from triage_native_target_leads import source_frames, main
from triage_target_purchase_candidates import integer


class NativeTargetLeadsTest(unittest.TestCase):
    def test_wrong_source_refused_before_decoder(self):
        with tempfile.TemporaryDirectory() as tmp:
            source=Path(tmp)/"source.mp4"
            source.write_bytes(b"wrong")
            with self.assertRaisesRegex(ValueError,"Wrong original recording"):
                next(source_frames(source))

    def test_wrong_model_refused_before_reading_recording(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            (root/"inference.onnx").write_bytes(b"wrong")
            (root/"inference.yml").write_bytes(b"wrong")
            with self.assertRaisesRegex(ValueError,"Wrong recognition model"):
                main(root/"missing.mp4",root)

    def test_explicit_debit_counters_only(self):
        self.assertEqual(3,integer("3",.9))
        for text,conf in (("3",.8999),("三",1.),("3?",1.),("-3",1.),("3",float("nan")),("3",1.01)):
            self.assertIsNone(integer(text,conf))
