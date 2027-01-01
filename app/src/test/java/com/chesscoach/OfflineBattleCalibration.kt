package com.chesscoach

import com.chesscoach.OfflineBattleDataset.Example
import com.chesscoach.OfflineBattleDataset.Outcome
import com.chesscoach.OfflineBattleDataset.VerifiedFacts
import kotlin.math.abs

/** Offline evaluation only. The predictor receives neither result nor end frame.
 * Each match has equal weight regardless of how many rounds were labelled.
 */
internal object OfflineBattleCalibration {
    data class Input(val patch: OfflineBattleDataset.Patch, val stage: String,
        val own: OfflineBattleDataset.SideLabel, val opponent: OfflineBattleDataset.SideLabel)
    data class Forecast(val win: Double, val loss: Double, val draw: Double) {
        fun valid() = listOf(win, loss, draw).all { it in 0.0..1.0 } &&
            abs(win + loss + draw - 1.0) <= 1e-9
    }
    data class Report(val matches: Int, val rounds: Int, val covered: Int,
        val brier: Double?, val trainingPriorBrier: Double?, val winCalibrationError: Double?)

    private fun brier(p: Forecast, actual: Outcome): Double {
        fun term(probability: Double, outcome: Outcome): Double {
            val delta = probability - if (actual == outcome) 1.0 else 0.0
            return delta * delta
        }
        return term(p.win, Outcome.WIN) + term(p.loss, Outcome.LOSS) + term(p.draw, Outcome.DRAW)
    }

    fun evaluate(train: List<Example>, validation: List<Example>, facts: VerifiedFacts,
                 predict: (Input) -> Forecast?): Report? {
        if (OfflineBattleDataset.splitIssues(train, validation, facts).isNotEmpty()) return null
        val all = train + validation
        if (all.distinctBy { it.matchKey to it.stage }.size != all.size ||
            all.distinctBy { it.start.recordingSha256 to it.start.videoOffsetMs }.size != all.size)
            return null
        val trainingMatches = train.groupBy { it.matchKey }.values
        fun frequency(y: Outcome) = trainingMatches.map { rounds ->
            rounds.count { it.outcome == y }.toDouble() / rounds.size
        }.average()
        val prior = Forecast(frequency(Outcome.WIN), frequency(Outcome.LOSS), frequency(Outcome.DRAW))
        val groups = validation.groupBy { it.matchKey }.values
        val residual = DoubleArray(10)
        var modelScore = 0.0
        var priorScore = 0.0
        var covered = 0
        for (match in groups) {
            val weight = 1.0 / groups.size / match.size
            for (sample in match) {
                val input = Input(sample.patch, sample.stage!!, sample.own, sample.opponent!!)
                val p = predict(input) ?: continue
                if (!p.valid()) return null
                val actual = sample.outcome!!
                covered++
                modelScore += weight * brier(p, actual)
                priorScore += weight * brier(prior, actual)
                val bin = (10 * p.win).toInt().coerceAtMost(9)
                residual[bin] += weight * (p.win - if (actual == Outcome.WIN) 1.0 else 0.0)
            }
        }
        // Coverage gaps must never make a model look better by skipping hard rounds.
        if (covered != validation.size)
            return Report(groups.size, validation.size, covered, null, null, null)
        return Report(groups.size, validation.size, covered, modelScore, priorScore,
            residual.sumOf { abs(it) })
    }
}
