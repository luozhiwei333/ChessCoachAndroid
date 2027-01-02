import sys
from pathlib import Path
from unittest import TestCase
from unittest.mock import patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"data"))
import audit_jcc_skill_schema as audit


class SkillSchemaTest(TestCase):
    def test_literal_vectors_and_empty_piece_rejected(self):
        self.assertEqual((("7","8","9"),("12%","15%","18%")),audit.vectors("7/8/9|12%/15%/18%"))
        for malformed in ("", "7/8|", "7/8||9/10", "NaN/2/3", "2*3", "1e3", None):
            self.assertIsNone(audit.vectors(malformed))

    def test_suffix_is_not_a_formula(self):
        c=audit.detail_association("7/8/9","演示：7(系数) 7/8/9|嵌套：25=5的500%")
        self.assertEqual(1,c["detail_suffixes"])
        self.assertFalse(c["exact_order"])
        self.assertTrue(c["nonempty_multiset"])
        self.assertFalse(audit.detail_association("1/2/3","演示 3/2/1")["nonempty_multiset"])

    def test_star_extension_must_keep_order(self):
        rows={i:{"skillBriefValue":"1/2/3|4/5/6"} for i in (1,2,3,4)}
        rows[4]={"skillBriefValue":"1/2/3/4|4/5/6/7"}
        self.assertTrue(audit.star_vector_shape(rows)["every_segment_3_to_4"])
        rows[4]={"skillBriefValue":"1/2/9/4|4/5/6/7"}
        self.assertFalse(audit.star_vector_shape(rows)["star4_prefix"])
        rows[4]={"skillBriefValue":"1||3"}
        self.assertTrue(audit.star_vector_shape(rows)["malformed"])

    def test_skill_renderer_and_sdk_scope(self):
        sdk='var Je=let y=n[0];skillBriefValue:y.skillBriefValue,skillValueDesc:y.skillValueDesc&&y.skillValueDesc.split(`|`),skillDesc:y.skillDesc;return c.sort'
        ui='innerHTML:t._s(t.render_data.skillDesc)'
        with patch.object(audit,"display_schema_evidence",return_value=True):
            self.assertTrue(audit.sdk_binding(sdk,ui))
            self.assertFalse(audit.sdk_binding(sdk,"skillDesc"))
            self.assertFalse(audit.sdk_binding(sdk.replace("skillDesc:y.skillDesc","")+ "skillDesc:y.skillDesc",ui))

    def test_cues_are_simultaneous_not_executable(self):
        flags=audit.cues("选最近的敌人，冲刺并影响当前目标邻格，持续3秒。")
        for key in ("nearest","movement","current_target","neighbor","timed","multiple_position_cues"):
            self.assertTrue(flags[key])
        self.assertFalse(flags["random"])
