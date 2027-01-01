package com.chesscoach

import org.junit.Assert.*
import org.junit.Test

class OfflineBattleDatasetTest {
    private val d=OfflineBattleDataset
    // Synthetic fixture. These are not real S19 champion or item facts.
    private val patch=OfflineBattleDataset.Patch("jcc_cn","S19","fixture-build","fixture-patch")
    private val facts=OfflineBattleDataset.VerifiedFacts(patch,true,setOf("c1"),setOf("item"),setOf("trait"),setOf("augment"))
    private val unit=OfflineBattleDataset.UnitLabel("instance","c1",1,BoardPosition(0,0),listOf("item"))
    private val side=OfflineBattleDataset.SideLabel(true,listOf(unit),listOf("trait"),listOf("augment"))
    private fun sample(match:String="m1", recording:String="a".repeat(64)):OfflineBattleDataset.Example =
        OfflineBattleDataset.Example(match,patch,"2-1",OfflineBattleDataset.FrameRef("start",0,recording),
            OfflineBattleDataset.FrameRef("end",5000,recording),side,side,OfflineBattleDataset.Outcome.WIN,
            OfflineBattleDataset.LabelQuality.MANUAL_REVIEWED)

    @Test fun completeReviewedSyntheticFixtureCanEnterDataset() {
        assertTrue(d.issues(sample(),facts).isEmpty())
        assertTrue(d.splitIssues(listOf(sample()),listOf(sample("m2","b".repeat(64))),facts).isEmpty())
    }

    @Test fun missingOrWeakEvidenceCannotTrainEvenWhenOtherFieldsPresent() {
        val base=sample()
        assertTrue("weak_label" in d.issues(base.copy(quality=OfflineBattleDataset.LabelQuality.WEAK_CANDIDATE),facts))
        assertTrue("outcome_unknown" in d.issues(base.copy(outcome=null),facts))
        assertTrue("opponent_board_incomplete" in d.issues(base.copy(opponent=null),facts))
        assertTrue("own_unit_fields_unknown_or_conflicting" in d.issues(base.copy(own=side.copy(units=listOf(unit.copy(star=null)))),facts))
        assertTrue("own_trait_or_augment_unknown" in d.issues(base.copy(own=side.copy(augmentIds=null)),facts))
        assertTrue("patch_or_mechanics_unverified" in d.issues(base,facts.copy(mechanicsVerified=false)))
        assertTrue("patch_or_mechanics_unverified" in d.issues(base.copy(patch=patch.copy(game="pc_tft")),facts))
    }

    @Test fun rejectsDuplicateCellsAndNonIndependentFrames() {
        val base=sample()
        assertTrue("own_unit_fields_unknown_or_conflicting" in d.issues(
            base.copy(own=side.copy(units=listOf(unit,unit.copy(instanceId="other")))),facts))
        assertTrue("frame_evidence_invalid" in d.issues(base.copy(end=base.start),facts))
    }

    @Test fun adjacentClipsFromSameMatchOrRecordingNeverSplitAcrossEvaluation() {
        val base=sample()
        assertTrue("match_leakage" in d.splitIssues(listOf(base),listOf(sample("m1","b".repeat(64))),facts))
        assertTrue("recording_leakage" in d.splitIssues(listOf(base),listOf(sample("m2")),facts))
        assertTrue("empty_split" in d.splitIssues(listOf(base),emptyList(),facts))
    }

    private val metrics = OfflineBattleCalibration
    private val win = OfflineBattleCalibration.Forecast(1.0, 0.0, 0.0)
    private val validation = sample("m2", "b".repeat(64))

    @Test fun scoreByMatchAndUseOnlyTrainingPrior() {
        val loss = validation.copy(outcome=OfflineBattleDataset.Outcome.LOSS)
        val loss2 = loss.copy(stage="2-2", start=loss.start.copy(videoOffsetMs=6000),
            end=loss.end.copy(videoOffsetMs=8000))
        val other = sample("m3", "c".repeat(64))
        val report = metrics.evaluate(listOf(sample()), listOf(loss, loss2, other), facts) {
            OfflineBattleCalibration.Forecast(0.5, 0.5, 0.0)
        }!!
        assertEquals(2, report.matches)
        assertEquals(3, report.covered)
        assertEquals(0.5, report.brier!!, 1e-9)
        assertEquals(1.0, report.trainingPriorBrier!!, 1e-9)
        assertEquals(0.0, report.winCalibrationError!!, 1e-9)
    }

    @Test fun drawsAreIndependentAndProbabilityOneGoesInLastBin() {
        val draw = validation.copy(outcome=OfflineBattleDataset.Outcome.DRAW)
        val report = metrics.evaluate(listOf(sample()), listOf(draw), facts) { win }!!
        assertEquals(2.0, report.brier!!, 1e-9)
        assertEquals(1.0, report.winCalibrationError!!, 1e-9)
    }

    @Test fun missingOrInvalidForecastCannotImproveScores() {
        val train = listOf(sample())
        val test = listOf(validation)
        val missing = metrics.evaluate(train, test, facts) { null }!!
        assertEquals(0, missing.covered)
        assertNull(missing.brier)
        assertNull(missing.trainingPriorBrier)
        assertNull(missing.winCalibrationError)
        assertNull(metrics.evaluate(train, test, facts) { win.copy(win=Double.NaN) })
        assertNull(metrics.evaluate(train, test, facts) { win.copy(draw=0.1) })
    }

    @Test fun leakageAndDuplicatesRejectedBeforePrediction() {
        val train = listOf(sample())
        for (test in listOf(train, listOf(validation, validation),
            listOf(validation, validation.copy(stage="2-2")),
            listOf(validation.copy(quality=OfflineBattleDataset.LabelQuality.WEAK_CANDIDATE)))) {
            assertNull(metrics.evaluate(train, test, facts) { error("should not reach predictor") })
        }
    }
}
