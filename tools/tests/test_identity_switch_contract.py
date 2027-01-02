import unittest
from tools.board.identity_switch_contract import switch_evidence


class IdentitySwitchContractTest(unittest.TestCase):
    def test_direct_current_wins_over_stale_history(self):
        self.assertEqual(("B","direct"),switch_evidence("B",["A","A"],1.0))

    def test_unknown_independent_from_geometry_and_unreliable_anchors(self):
        for anchors,score in [(["A","A"],.4999),(["A","B"],1.),(["A",None],1.),
                              (["A","A"],float("nan"))]:
            self.assertEqual((None,"unknown"),switch_evidence(None,anchors,score))

    def test_synthetic_stale_label_risk_remains_visible(self):
        # A held-out replacement visually similar to the old track can inherit A
        # under the prior causal rule. This demonstrates a risk, not a desired action.
        self.assertEqual(("A","causal"),switch_evidence(None,["A","A"],.50))
