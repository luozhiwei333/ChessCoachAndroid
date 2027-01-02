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

    def test_duplicate_literals_are_ambiguous_even_with_matching_order(self):
        self.assertEqual({},audit.unique_literal_pairs("1/2/3|1/2/3","a 1/2/3|b 1/2/3"))
        self.assertEqual({},audit.unique_literal_pairs("1/2/3","a 1/2/3|b 1/2/3"))
        self.assertEqual({},audit.unique_literal_pairs("1/2/3","1/2/3"))

    def test_unique_reordered_literal_requires_nonempty_prefix(self):
        self.assertEqual({0:(1,"a"),1:(0,"b")},
                         audit.unique_literal_pairs("1/2/3|4/5/6","b 4/5/6|a 1/2/3"))
        self.assertEqual({},audit.unique_literal_pairs("1||3","a 1|c 3"))
        self.assertEqual({},audit.unique_literal_pairs("1/2/3","a 7=1/2/3"))

    def test_four_star_reordered_link_must_be_stable_and_extended(self):
        rows={s:{"skillBriefValue":"1/2/3|4/5/6","skillValueDesc":"b 4/5/6|a 1/2/3"} for s in (1,2,3)}
        rows[4]={"skillBriefValue":"1/2/3/4|4/5/6/7","skillValueDesc":"b 4/5/6/7|a 1/2/3/4"}
        result=audit.cross_star_literal_evidence(rows)
        self.assertEqual(2,result["stable_reordered_unique"])
        self.assertEqual(2,result["stable_three_to_four"])
        self.assertTrue(result["all_segments_stable_three_to_four"])
        rows[4]["skillValueDesc"]="a 1/2/3/4|b 4/5/6/7"
        self.assertEqual(0,audit.cross_star_literal_evidence(rows)["stable_four_star_unique"])

    def test_changed_prefix_or_duplicate_at_later_star_cannot_promote(self):
        rows={s:{"skillBriefValue":"1/2/3|4/5/6","skillValueDesc":"a 1/2/3|b 4/5/6"} for s in (1,2,3,4)}
        rows[4]["skillValueDesc"]="a updated 1/2/3|b 4/5/6"
        result=audit.cross_star_literal_evidence(rows)
        self.assertEqual(1,result["stable_four_star_unique"])
        self.assertEqual(0,result["stable_three_to_four"])
        rows[3]["skillValueDesc"]="a 1/2/3|b 4/5/6|c 4/5/6"
        self.assertEqual(0,audit.cross_star_literal_evidence(rows)["stable_four_star_unique"])

    def test_first_blocker_is_disjoint_and_does_not_promote(self):
        rows={s:{"skillBriefValue":"1/2/3|4/5/6|7/8/9|10/11/12",
                 "skillValueDesc":"a 1/2/3|b 4/5/6|c 7/8/9|d 10/11/12"}
              for s in (1,2,3,4)}
        rows[2]["skillValueDesc"]="a changed 1/2/3|b 4/5/6|c 7/8/9|d 10/11/12"
        rows[3]["skillValueDesc"]="a 1/2/3|b 4/5/6|c 7/8/9|d 10/11/12|duplicate 4/5/6"
        rows[4]["skillValueDesc"]="a 1/2/3|b 4/5/6|unparsed|c 7/8/9|d 10/11/12"
        self.assertEqual({"first_star2_prefix_changed":1,"first_star3_no_unique_link":1,
                          "first_star4_detail_index_changed":2},audit.cross_star_literal_blockers(rows))
        self.assertEqual(0,audit.cross_star_literal_evidence(rows)["stable_four_star_unique"])

    def test_stable_count_matches_strict_audit_not_vector_extension(self):
        rows={s:{"skillBriefValue":"1/2/3|4/5/6", "skillValueDesc":"b 4/5/6|a 1/2/3"}
              for s in (1,2,3,4)}
        self.assertEqual({"stable_all_four":2},audit.cross_star_literal_blockers(rows))
        self.assertEqual(0,audit.cross_star_literal_evidence(rows)["stable_three_to_four"])
        rows[4]["skillBriefValue"]="1||3"
        self.assertEqual({"first_star4_no_unique_link":2},audit.cross_star_literal_blockers(rows))

    def test_numeric_prefix_shape_and_exact_vector_literal_are_not_strict_links(self):
        values = ['1','2','3','4']
        rows={s:{"skillBriefValue":"1/2/3" if s<4 else "1/2/3/4",
                 "skillValueDesc":f"示例 {values[s-1]} 秒 " + ("1/2/3" if s<4 else "1/2/3/4")}
              for s in (1,2,3,4)}
        result=audit.prefix_shape_evidence(rows)
        self.assertEqual({"numeric_tokens_only_changed":1,"numeric_token_exact_current_star_match":1},result)
        self.assertEqual(0,audit.cross_star_literal_evidence(rows)["stable_four_star_unique"])
        rows[4]["skillValueDesc"]="示例 4 格 1/2/3/4"
        self.assertEqual({"non_numeric_structure_changed":1},audit.prefix_shape_evidence(rows))

    def test_numeric_prefix_multiple_tokens_and_missing_later_link(self):
        rows={s:{"skillBriefValue":"1/2/3" if s<4 else "1/2/3/4",
                 "skillValueDesc":f"示例 {s} 至 {s} 秒 " + ("1/2/3" if s<4 else "1/2/3/4")}
              for s in (1,2,3,4)}
        self.assertEqual({"numeric_tokens_only_changed":1,"numeric_token_multiple_matches":1},audit.prefix_shape_evidence(rows))
        rows[4]["skillValueDesc"]="示例 [4] 1/2/3/4|重复 1/2/3/4"
        self.assertEqual({"later_link_missing_or_changed":1},audit.prefix_shape_evidence(rows))

    def test_numeric_shape_does_not_invent_missing_star_value(self):
        rows={s:{"skillBriefValue":"1/2/3", "skillValueDesc":f"示例 {s} 秒 1/2/3"}
              for s in (1,2,3,4)}
        self.assertEqual({"numeric_tokens_only_changed":1,"numeric_token_vector_unavailable":1},
                         audit.prefix_shape_evidence(rows))


class LiteralContextTest(TestCase):
    def classify(self, wording, fourth="1/2/3/4"):
        rows={}
        for star in range(1,5):
            vector="1/2/3" if star<4 else fourth
            rows[star]={"skillBriefValue":vector,
                        "skillValueDesc":wording.replace("{}",str(star))+" "+vector}
        result=audit.Counter()
        counts=audit.prefix_shape_evidence(rows,result)
        self.assertEqual(counts,audit.prefix_shape_evidence(rows))
        self.assertEqual(sum(result.values()),counts["numeric_token_exact_current_star_match"])
        return result

    def test_explicit_label_separate_from_bonus(self):
        for label,kind in (("伤害","damage"),("治疗","healing"),("护盾","shield")):
            for name,bonus in (("物理","physical"),("法术","spell")):
                self.assertEqual({kind+"_"+bonus+"_bonus":1},
                                 self.classify(label+"：{}(【"+name+"加成】)"))

    def test_no_substring_or_unit_inference(self):
        for wording in ("次要伤害：{}(【法术加成】)", "治疗：{}%(【法术加成】)", "护盾：{}"):
            self.assertEqual({"other_wording":1},self.classify(wording))

    def test_no_composite_or_duplicate_promotion(self):
        self.assertEqual({"multiple_numbers":1},self.classify("伤害：10+{}(【法术加成】)"))
        self.assertEqual({},self.classify("伤害：{}+{}(【物理加成】)"))

    def test_fourth_star_rewrite_rejected_even_if_current_matches(self):
        self.assertEqual({"vector_not_three_to_four":1},
                         self.classify("伤害：{}(【法术加成】)","1/9/3/4"))


class DistanceScopeTest(TestCase):
    def scope(self,*descriptions):
        return audit.distance_scope({i:{"skillDesc":d} for i,d in
                                     enumerate(descriptions*4 if len(descriptions)==1 else descriptions,1)})

    def test_radius_and_filter_do_not_become_global_farthest(self):
        self.assertEqual("farthest_within_4_count_unspecified",self.scope("向4格内最远距离的敌人投掷"))
        self.assertEqual("farthest_explicit_exclusion_count_unspecified",self.scope("相距最远且暂未沉醉的敌人"))

    def test_counts_on_both_sides_and_repeat(self):
        self.assertEqual("nearest_count_2",self.scope("距离最近的2个敌人。距离最近的2个敌人"))
        self.assertEqual("nearest_count_3",self.scope("3名相距最近的敌人"))

    def test_star_change_preserved(self):
        self.assertEqual("nearest_count_drift_3_3_10_10",
                         self.scope(*(f"{n}个相距最近的敌人" for n in (3,3,10,10))))
        self.assertEqual("changed_across_stars",self.scope("最近的敌人","最近的敌人","最近的敌人","最远的敌人"))

    def test_unparsed_or_multiple_targets(self):
        for text in ("最近的友军","最远的敌人和最近的友军","1.5格内最远的敌人","2个最近的3名敌人"):
            self.assertEqual("unresolved_phrase",self.scope(text))
        self.assertEqual("multiple_distinct_phrases",self.scope("最近的敌人和最远的敌人"))

    def test_rewrite_positions_are_one_based_and_literal(self):
        v=("1","2","3")
        self.assertEqual("positions_1_3",audit.rewrite_positions([v,v,v,("1.0","2","4","5")]))
        self.assertEqual("uncomparable",audit.rewrite_positions([v,v,v,v]))


class DistanceRoleTest(TestCase):
    def role(self,*texts):
        return audit.distance_roles({s:{"skillDesc":text} for s,text in
                                     enumerate(texts*4 if len(texts)==1 else texts,1)})

    def test_aim_is_not_first_victim(self):
        self.assertEqual("farthest_aim_then_first_hit",
                         self.role("引导向相距最远的敌人，对第一个命中的敌人造成伤害"))
        self.assertEqual("unresolved",self.role("引导向最远的敌人。对第一个命中的敌人造成伤害"))

    def test_split_forms_and_modifiers(self):
        for text in ("分摊给2个最近的敌人","由最近的3名敌人分摊"):
            self.assertEqual("nearest_shared",self.role(text))
        self.assertEqual("nearest_damage_taken_modifier",self.role("最近的敌人受到的伤害提升"))

    def test_star_drift_and_repeated_roles(self):
        a="向最近的敌人发射光束"
        b="对最近的敌人造成伤害"
        self.assertEqual("nearest_launch_direction",self.role(a+"。"+a))
        self.assertEqual("multiple_roles",self.role(a+"。"+b))
        self.assertEqual("changed_roles",self.role(a,a,b,b))

    def test_unmatched_keyword_blocks_classification(self):
        self.assertEqual("unresolved",self.role("使最远的敌人沉醉，治疗最近的友军"))
        self.assertEqual("farthest_status_wording",self.role("使最远且暂未沉醉的敌人沉醉"))
