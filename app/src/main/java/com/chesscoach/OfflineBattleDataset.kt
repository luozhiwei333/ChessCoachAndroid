package com.chesscoach

/**
 * Offline training-data admission only. A real sample must have independently
 * reviewed pre-fight formations, versioned verified mechanics and a reviewed
 * outcome. Partial visual evidence can be stored for research but not train
 * or validate a battle predictor. This type has no live input or action API.
 */
internal object OfflineBattleDataset {
    data class Patch(val game: String,val season: String,val clientBuild: String,val balancePatch: String)
    data class VerifiedFacts(val patch: Patch,val mechanicsVerified: Boolean,val champions: Set<String>,
        val items: Set<String>,val traits: Set<String>,val augments: Set<String>)
    enum class LabelQuality { MANUAL_REVIEWED, WEAK_CANDIDATE }
    enum class Outcome { WIN, LOSS, DRAW }
    data class FrameRef(val id: String,val videoOffsetMs: Long,val recordingSha256: String)
    data class UnitLabel(val instanceId:String,val championId:String?,val star:Int?,
        val boardCell:BoardPosition?,val itemIds:List<String>?)
    data class SideLabel(val boardComplete:Boolean,val units:List<UnitLabel>,
        val activeTraitIds:List<String>?,val augmentIds:List<String>?)
    data class Example(val matchKey:String,val patch:Patch,val stage:String?,val start:FrameRef,val end:FrameRef,
        val own:SideLabel,val opponent:SideLabel?,val outcome:Outcome?,val quality:LabelQuality)

    private val sha=Regex("[a-f0-9]{64}")
    private val stagePattern=Regex("[1-9]-[1-7]")

    fun issues(example:Example, facts:VerifiedFacts):List<String> {
        val errors=mutableListOf<String>()
        val patch=example.patch
        if (patch.game!="jcc_cn" || patch.season!="S19" || patch.clientBuild.isBlank() ||
            patch.balancePatch.isBlank() || patch!=facts.patch || !facts.mechanicsVerified ||
            facts.champions.isEmpty()) errors.add("patch_or_mechanics_unverified")
        if (example.matchKey.isBlank() || example.stage==null || !stagePattern.matches(example.stage))
            errors.add("match_or_stage_unknown")
        if (example.start.id.isBlank() || example.end.id.isBlank() || example.start.id==example.end.id ||
            example.start.videoOffsetMs<0 || example.end.videoOffsetMs<=example.start.videoOffsetMs ||
            !sha.matches(example.start.recordingSha256) || example.start.recordingSha256!=example.end.recordingSha256)
            errors.add("frame_evidence_invalid")
        if (example.quality!=LabelQuality.MANUAL_REVIEWED) errors.add("weak_label")
        if (example.outcome==null) errors.add("outcome_unknown")
        fun side(name:String,label:SideLabel?) {
            if(label==null || !label.boardComplete || label.units.isEmpty() || label.units.size>28) {
                errors.add("${name}_board_incomplete")
                return
            }
            val units=label.units
            val cells=units.map { it.boardCell }
            if(units.any { it.instanceId.isBlank() || it.championId==null || it.championId !in facts.champions ||
                    it.star==null || it.star !in 1..3 || it.boardCell==null || it.boardCell.row !in 0..3 || it.boardCell.column !in 0..6 ||
                    it.itemIds==null || it.itemIds.any { item -> item !in facts.items } } ||
                units.map { it.instanceId }.distinct().size!=units.size || cells.distinct().size!=cells.size)
                errors.add("${name}_unit_fields_unknown_or_conflicting")
            if(label.activeTraitIds==null || label.activeTraitIds.any { it !in facts.traits } ||
                label.augmentIds==null || label.augmentIds.any { it !in facts.augments })
                errors.add("${name}_trait_or_augment_unknown")
        }
        side("own",example.own);side("opponent",example.opponent)
        return errors
    }

    /** Split by entire recorded match AND recording source, never adjacent clips. */
    fun splitIssues(train:List<Example>,validation:List<Example>,facts:VerifiedFacts):List<String> {
        val errors=mutableListOf<String>()
        if(train.isEmpty() || validation.isEmpty()) errors.add("empty_split")
        if(train.any { issues(it,facts).isNotEmpty() } || validation.any { issues(it,facts).isNotEmpty() })
            errors.add("inadmissible_sample")
        if(train.map { it.matchKey }.toSet().intersect(validation.map { it.matchKey }.toSet()).isNotEmpty())
            errors.add("match_leakage")
        if(train.map { it.start.recordingSha256 }.toSet().intersect(validation.map { it.start.recordingSha256 }.toSet()).isNotEmpty())
            errors.add("recording_leakage")
        return errors
    }
}
