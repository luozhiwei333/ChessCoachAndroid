import unittest
from pathlib import Path
import sys
from urllib.error import URLError
from unittest.mock import patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"data"))
from audit_jcc_patch_semantics import (parse_fields,select_field,vec,relation,classify,audit,same_fields)

class PatchSemanticTests(unittest.TestCase):
    def test_certificate_failure_is_not_retried(self):
        from audit_jcc_patch_semantics import fetch
        with patch('audit_jcc_patch_semantics.urlopen',side_effect=URLError('certificate verify failed')) as opener:
            with self.assertRaises(URLError):
                fetch('19.19.3')
            opener.assert_called_once()

    def test_exact_label_not_unrelated_token(self):
        values=parse_fields("伤害：10(【法术加成】) 10/20/30|次要伤害：20(【法术加成】) 20/30/40","10/20/30|20/30/40")
        self.assertEqual(select_field(values,"伤害",None),("法术加成",(10,20,30)))
        self.assertEqual(classify(select_field(values,"伤害",None)[1],(1,2,3),(20,30,40)),"different")

    def test_mixed_coefficient_disambiguates_damage_label(self):
        values=parse_fields("伤害：10(【法术加成】) 10/20/30|伤害：60=50(【物理加成】)+10(【法术加成】) 50/60/70",
                            "10/20/30|50/60/70")
        self.assertEqual(select_field(values,"伤害","物理加成"),("物理加成",(50,60,70)))
        self.assertEqual(select_field(values,"伤害","法术加成"),("法术加成",(10,20,30)))
        with self.assertRaises(ValueError):
            select_field(values,"伤害",None)

    def test_same_coefficient_mixed_units_rejected(self):
        with self.assertRaises(ValueError):
            parse_fields("伤害：20=10(【物理加成】)+10(【法术加成】) 10/20/30","10/20/30")

    def test_brief_mismatch_rejected(self):
        with self.assertRaises(ValueError):
            parse_fields("伤害：10(【法术加成】) 10/20/30","10/20/31")

    def test_only_two_value_prefix_without_third_star_guess(self):
        self.assertEqual(relation((27,40,999),(27,40)),"two_value_prefix")
        self.assertEqual(relation((27,40,999),(27,40,1)),"different")
        self.assertEqual(classify((27,40,999),(25,38),(27,40)),"new_two_value_prefix")

    def test_unstated_announcement_unit_separate_from_local(self):
        def row(skill="Synthetic"):
            return dict(setid="19",heroType="0",showHeroTag="1",name="艾希",skillName=skill,
                        skillValueDesc="攻击速度：50=30%+20%(【法术加成】) 20/20/20|每支箭矢的伤害：33(【物理加成】) 33/50/76",skillBriefValue="20/20/20|33/50/76")
        old=new={"1123":row()}
        c=dict(target="艾希",attribute="每支箭矢的伤害",before="35/53/80",after="33/50/76",unit="法术加成")
        r=audit(old,new,[c])[0]
        self.assertEqual(r["announcement_unit"],"not_stated")
        self.assertEqual(r["source_unit"],"物理加成")
        self.assertEqual(r["local_unit_status"],"conflict")
        self.assertEqual(r["states"],("new_exact","new_exact"))
        self.assertEqual(audit(old,new,[dict(c,unit="公告未明确")])[0]["local_unit_status"],"unspecified")
        duplicate={"1123":row(),"1124":row()}
        self.assertEqual(audit(duplicate,new,[c])[0]["states"],("unknown","unknown"))

    def test_new_old_classification_requires_distinct_vectors(self):
        with self.assertRaises(ValueError):
            classify((1,2,3),(1,2),(1,2))

if __name__=="__main__":
    unittest.main()

