from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from tools.bench import replay_candidate_whole_group_scope as candidate


class CandidateScopeWrapperTest(unittest.TestCase):
    def test_fixed_candidate_only_and_restore_on_failure(self):
        original=candidate.base.MODEL_SHA
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp)
            def run(archive,models):
                self.assertEqual(root,models)
                self.assertEqual({**candidate.ORIGINAL,"det/inference.onnx":candidate.CANDIDATE},
                                 candidate.base.MODEL_SHA)
                raise RuntimeError("measurement failed")
            with patch.object(candidate.base,"real_replay",side_effect=run):
                with self.assertRaises(RuntimeError):
                    candidate.replay(root/"archive.zip",root)
        self.assertIs(original,candidate.base.MODEL_SHA)

    def test_refuses_changed_contract_and_checkout_path(self):
        with patch.object(candidate.base,"MODEL_SHA",{}):
            with self.assertRaises(ValueError):
                candidate.replay(Path("/tmp/a"),Path("/tmp/b"))
        with self.assertRaises(ValueError):
            candidate.replay(Path("/tmp/a"),Path(candidate.__file__).resolve().parents[2])
