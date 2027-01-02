import sys
from pathlib import Path
import unittest
from hashlib import sha256
from urllib.error import HTTPError, URLError
from unittest.mock import MagicMock, patch

sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"data"))
from audit_jcc_official_schema import (active_tabs, named_tab, schema_evidence,
    group_stars, signature, roster_matches, historic_stats, trait_names, anchor_check,
    display_schema_evidence, display_ui_evidence, fetch, SOURCES, star_audit, STAT_FIELDS)


def hero(name, species="1", job="-1", price="5"):
    return dict(setid="19", heroType="0", showHeroTag="1", name=name,
                species=species, **{"class":job}, price=price, initHP=100)


def four(name="Example", ident="123", species="1"):
    return {str(i)+ident: hero(name,species=species) for i in range(1,5)}


class OfficialSchemaTest(unittest.TestCase):
    def test_transient_read_retries_only_same_pinned_source_once(self):
        url = "https://example.invalid/pinned.js"
        data = b"checked snapshot"
        response = MagicMock()
        response.__enter__.return_value.geturl.return_value = url
        response.__enter__.return_value.read.return_value = data
        for error in (URLError(TimeoutError("handshake timed out")),
                      HTTPError(url, 503, "temporary", {}, None)):
            with (self.subTest(error=error),
                  patch.dict(SOURCES, {"example": (url, sha256(data).hexdigest())}),
                  patch("audit_jcc_official_schema.urlopen", side_effect=[error, response]) as open_url,
                  patch("audit_jcc_official_schema.time.sleep") as sleep,
                  patch("builtins.print")):
                self.assertEqual(fetch("example"), data.decode())
                self.assertEqual(open_url.call_count, 2)
                self.assertEqual([call.args[0].full_url for call in open_url.call_args_list], [url, url])
                sleep.assert_called_once_with(1)

    def test_network_retry_does_not_bypass_failure_or_source_drift(self):
        url = "https://example.invalid/pinned.js"
        data = b"checked snapshot"
        with patch.dict(SOURCES, {"example": (url, sha256(data).hexdigest())}):
            timeout = URLError(TimeoutError("handshake timed out"))
            for error, attempts in ((timeout,2), (HTTPError(url,403,"denied",{},None),1),
                                    (URLError("certificate verify failed"),1)):
                with (self.subTest(error=error),
                      patch("audit_jcc_official_schema.urlopen", side_effect=error) as open_url,
                      patch("audit_jcc_official_schema.time.sleep"),
                      patch("builtins.print")):
                    with self.assertRaises(URLError):
                        fetch("example")
                    self.assertEqual(open_url.call_count, attempts)
            for actual_url, actual_data in ((url,b"changed"), ("https://other.invalid/",data)):
                response = MagicMock()
                response.__enter__.return_value.geturl.return_value = actual_url
                response.__enter__.return_value.read.return_value = actual_data
                with (patch("audit_jcc_official_schema.urlopen", return_value=response) as open_url,
                      patch("audit_jcc_official_schema.time.sleep") as sleep,
                      patch("builtins.print")):
                    with self.assertRaises(RuntimeError):
                        fetch("example")
                    self.assertEqual(open_url.call_count, 1)
                    sleep.assert_not_called()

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


class StarAuditTest(unittest.TestCase):
    def rows(self):
        rows = {i: dict.fromkeys(STAT_FIELDS, "1") for i in range(1, 5)}
        rows[1]["sellPrice"] = "7"
        rows[1]["price"] = "5"
        for i, value in enumerate((45, 68, 101, 135), 1):
            rows[i]["initAttackDamage"] = value
        return rows

    def test_rounding_uses_observed_second_and_display_cost(self):
        changed, counts = star_audit({"a": self.rows()})
        self.assertEqual(1, counts["initAttackDamage", "second", "7", "match"])
        self.assertEqual(1, counts["initAttackDamage", "direct_third", "7", "match"])
        self.assertEqual(1, counts["initAttackDamage", "from_second", "7", "different"])
        self.assertEqual(1, changed["initAttackDamage", 3])
        self.assertEqual(6, sum(counts.values()))

    def test_zero_is_not_a_scaling_match(self):
        rows = self.rows()
        for row in rows.values():
            row["initAttackDamage"] = 0
        _, counts = star_audit({"a": rows})
        self.assertEqual(3, sum(v for k, v in counts.items() if k[-1] == "zero_base"))

    def test_all_fields_and_stars_required(self):
        for bad in (None, -1, False, "NaN", "inf"):
            rows = self.rows()
            rows[4]["armor"] = bad
            with self.assertRaises(ValueError):
                star_audit({"a": rows})
        with self.assertRaises(ValueError):
            star_audit({"a": {1: self.rows()[1]}})


if __name__ == "__main__":
    unittest.main()

