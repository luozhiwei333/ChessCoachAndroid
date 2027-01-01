import sys
from pathlib import Path
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"data"))
from audit_jcc_official_schema import (active_tabs, named_tab, schema_evidence,
    group_stars, signature, roster_matches, historic_stats, trait_names, anchor_check,
    display_schema_evidence, display_ui_evidence)


def hero(name, species="1", job="-1", price="5"):
    return dict(setid="19", heroType="0", showHeroTag="1", name=name,
                species=species, **{"class":job}, price=price, initHP=100)


def four(name="Example", ident="123", species="1"):
    return {str(i)+ident: hero(name,species=species) for i in range(1,5)}


class OfficialSchemaTest(unittest.TestCase):
    def test_active_named_tabs_ignore_comments_and_nested_fields(self):
        cfg = """season_tabs: [
 // {mode: "16", season: "S19", name: "Target", set_name: "Target", sdk:'sdk'},
 {mode: "19", season: "S20", name: "Target", set_name: "Target", hex_data:[{name:"Other"}], sdk:'sdk'},
 ]"""
        self.assertEqual(named_tab(active_tabs(cfg),"Target")["mode"],"19")
        with self.assertRaises(ValueError):
            named_tab(active_tabs(cfg),"Other")
        with self.assertRaises(ValueError):
            named_tab(active_tabs(cfg)*2,"Target")

    def test_sdk_evidence_requires_all_source_markers(self):
        # Synthetic text exercises marker completeness; does not attest provenance.
        markers = ("dealCommOriginChessData", ".$star=+e[0]", "e.substring(1)",
                   ".$same_id=n", "n.sort((e,t)=>e.$star-+t.$star)", "Mode19S20")
        self.assertTrue(schema_evidence(" ".join(markers)))
        self.assertFalse(schema_evidence(" ".join(markers[:-1])))

    def test_display_schema_requires_mode_chain_and_shared_transform(self):
        chain=("Mode19S20:ym", "MODE_NAME:`Mode19S20`},Fp)",
              "getModeGameData:()=>qp","mode:`19`,season:`20`",
              "V(Kp,e.arrNameData,t)","Kp={hero:Wp,chess:Up",
              "Wp=e=>Up(e)","datakey:`mode19s20chess`",
              "let r=R(e),i=Rp(e)","R=function()","return Je(t,n,e)")
        transform="var Je= ... price:y.sellPrice ... return c.sort"
        sdk=" ".join(chain)+(transform)
        self.assertTrue(display_schema_evidence(sdk))
        self.assertFalse(display_schema_evidence(sdk.replace("R(e)","S(e)")))
        self.assertFalse(display_schema_evidence(sdk.replace("price:y.sellPrice","price:y.price")+" price:y.sellPrice"))

    def test_public_ui_rendered_price_labels(self):
        ui='placeholder:"费用" ... t._s(e.price) ... staticClass:"icon-price"'
        self.assertTrue(display_ui_evidence(ui))
        self.assertFalse(display_ui_evidence(ui.replace("e.price","e.sellPrice")))

    def test_display_cost_comparison_preserves_raw_price_mismatch(self):
        data=four("Seven","123")
        for row in data.values():
            row["sellPrice"]="7"
        g=group_stars({"setId":"19","data":data})
        local=[dict(id="seven",name="Seven",cost=7,traits=["A"])]
        self.assertEqual(roster_matches(local,g,{"1":"A"},{}),{})
        self.assertEqual(roster_matches(local,g,{"1":"A"},{},"sellPrice"),{"seven":"123"})
        self.assertEqual(g["123"][1]["price"],"5")

    def test_grouping_rejects_incomplete_or_nonconstant_identity(self):
        data = four()
        self.assertEqual(set(group_stars({"setId":"19","data":data})["123"]),{1,2,3,4})
        data.pop("4123")
        with self.assertRaises(ValueError):
            group_stars({"setId":"19","data":data})
        data = four()
        data["3123"]["species"] = "2"
        with self.assertRaises(ValueError):
            group_stars({"setId":"19","data":data})

    def test_grouping_rejects_unexpected_explicit_schema(self):
        data = four()
        data["1123"]["$star"] = 1
        with self.assertRaises(ValueError):
            group_stars({"setId":"19","data":data})

    def test_variant_disambiguation_requires_full_unique_signature(self):
        data = {**four("Same","123","1"), **four("Same","124","2|3")}
        groups = group_stars({"setId":"19","data":data})
        race = {"1":"A","2":"B","3":"C"}
        local = [
            dict(id="p",name="Same（A）",cost=5,traits=["A"]),
            dict(id="q",name="Same（B）",cost=5,traits=["B","C"]),
            dict(id="r",name="Same（partial）",cost=5,traits=["B"]),
        ]
        self.assertEqual(roster_matches(local,groups,race,{}),{"p":"123","q":"124"})
        self.assertEqual(roster_matches(local+[dict(local[0],id="d")],groups,race,{}),{"q":"124"})
        self.assertIsNone(signature(hero("Same","404"),race,{}))

    def test_trait_names_use_source_specific_scope_key(self):
        race = {"setId":"19","data":{"1":{"id":"1","name":"A","setid":"19"}}}
        job = {"setId":"19","data":{"2":{"id":"2","name":"B","setID":"19"}}}
        self.assertEqual(trait_names(race,"race"),{"1":"A"})
        self.assertEqual(trait_names(job,"job"),{"2":"B"})
        with self.assertRaises(ValueError):
            trait_names(job,"race")

    def test_known_class_sentinel_and_anchor_cost(self):
        data = four("Same","123")
        for star in "234":
            data[star+"123"]["class"] = "0"
        g = group_stars({"setId":"19","data":data})
        self.assertEqual(anchor_check(g,[("Same",5),("Same",4),("Other",5)]),1)
        data["3123"]["class"] = "22"
        with self.assertRaises(ValueError):
            group_stars({"setId":"19","data":data})

    def test_history_one_star_uses_verified_group_without_merging_variants(self):
        data = {**four("Unique","123"), **four("Same","124"), **four("Same","125")}
        data["2123"]["initHP"] = 150
        g = group_stars({"setId":"19","data":data})
        self.assertEqual(historic_stats(g,[("x","Unique","initHP",100),
            ("x","Unique","initHP",150),("x","Same","initHP",100)]),
            ["match","different","name_ambiguous"])


if __name__ == "__main__":
    unittest.main()

