package com.chesscoach
import org.junit.Assert.*
import org.junit.Test
class SharedPoolTrackerTest {
 private fun verifiedOdds(values: Map<Int, Float>) = SharedPoolTracker.CostOdds(
  values, productId = GameDataIdentity.PRODUCT_JCC_CN, region = "CN",
  gamePatch = "19.2d", locale = "zh_CN", sourceRef = "unit-test-fixture", verifiedForTarget = true
 )
 private val profile = SharedPoolTracker.PoolProfile("S19", mapOf(1 to 29, 2 to 22), mapOf(1 to setOf("A", "B"), 2 to setOf("C")), productId = GameDataIdentity.PRODUCT_JCC_CN, region = "CN", gamePatch = "19.2d", locale = "zh_CN", sourceRef = "unit-test-fixture", verifiedForTarget = true)

 @Test fun rejectsUnpinnedPoolProfile() {
  assertThrows(IllegalArgumentException::class.java) {
   SharedPoolTracker.PoolProfile("S18", mapOf(1 to 29), mapOf(1 to setOf("A")),
    productId = GameDataIdentity.PRODUCT_JCC_CN, region = "CN", gamePatch = "19.2d",
    locale = "zh_CN", sourceRef = "fixture", verifiedForTarget = true)
  }
  assertThrows(IllegalArgumentException::class.java) {
   SharedPoolTracker.PoolProfile("S19", mapOf(1 to 29), mapOf(1 to setOf("A")),
    productId = GameDataIdentity.PRODUCT_JCC_CN, region = "CN", gamePatch = "19.2",
    locale = "zh_CN", sourceRef = "fixture", verifiedForTarget = true)
  }
 }

 @Test fun unverifiedOrTftCostOddsCannotProduceExactPoolPredictions() {
  val sight = listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList()))
  val noProvenance = SharedPoolTracker.CostOdds(mapOf(1 to 1f))
  val result = SharedPoolTracker.predict(profile,setOf("me"),sight,null,noProvenance,setOf("A"),1000)
  assertFalse(result.isComplete)
  assertTrue(result.explanation.contains("已核验"))
  val tftOdds = verifiedOdds(mapOf(1 to 1f)).copy(productId = GameDataIdentity.PRODUCT_TFT_CN)
  val rejected = SharedPoolTracker.predict(profile,setOf("me"),sight,null,tftOdds,setOf("A"),1000)
  assertFalse(rejected.isComplete)
 }

 @Test fun rejectsTftPoolProfile() {
  assertThrows(IllegalArgumentException::class.java) {
   SharedPoolTracker.PoolProfile("TEST", mapOf(1 to 29), mapOf(1 to setOf("A")),
    productId = GameDataIdentity.PRODUCT_TFT_CN, region = "CN", gamePatch = "19.2d")
  }
 }
 @Test fun rejectsNonCnPoolProfile() {
  assertThrows(IllegalArgumentException::class.java) {
   SharedPoolTracker.PoolProfile("TEST", mapOf(1 to 29), mapOf(1 to setOf("A")),
    productId = GameDataIdentity.PRODUCT_JCC_CN, region = "TW", gamePatch = "19.2d")
  }
 }

 @Test fun countsStarsAndShopCopies() {
  val r = SharedPoolTracker.predict(profile, setOf("me","opp"), listOf(SharedPoolTracker.PlayerSight("me",1000,true,listOf(SharedPoolTracker.SeenUnit("A",2,.99f))), SharedPoolTracker.PlayerSight("opp",1000,true,listOf(SharedPoolTracker.SeenUnit("A",1,.99f)))), SharedPoolTracker.ShopSight(1000,true,listOf(SharedPoolTracker.SeenUnit("A",1,.99f))), SharedPoolTracker.verifiedOdds(mapOf(1 to .5f,2 to .5f)), setOf("A"),1000)
  val p=r.predictions.single(); assertEquals(4,p.observedCopies); assertEquals(25,p.remainingCopies); assertEquals(54,p.remainingTierPool); assertTrue(r.isComplete)
 }
 @Test fun transientUnpurchasedShopOffersDoNotReduceNextRefreshPool() {
  fun prediction(shop: SharedPoolTracker.ShopSight?) =
   SharedPoolTracker.predict(
    profile,setOf("me"),
    listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),
    shop,
    SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000
   ).predictions.single()
  val withoutShop = prediction(null)
  val withShop = prediction(SharedPoolTracker.ShopSight(
   1000,true,listOf(SharedPoolTracker.SeenUnit("A",1,.99f))
  ))
  assertEquals(withoutShop.observedCopies,withShop.observedCopies)
  assertEquals(withoutShop.remainingCopies,withShop.remainingCopies)
  assertEquals(withoutShop.chanceAtLeastOneInFiveSlots,withShop.chanceAtLeastOneInFiveSlots,0.000001f)
 }

 @Test fun missingOpponentSightBlocksPrediction() {
  val r=SharedPoolTracker.predict(profile,setOf("me","opp"),listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),SharedPoolTracker.ShopSight(1000,true,emptyList()),SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000)
  assertFalse(r.isComplete); assertEquals(listOf("opp"),r.unknownPlayers); assertTrue(r.predictions.isEmpty())
 }
 @Test fun observedCopiesLowerAppearanceProbability() {
  fun odds(units:List<SharedPoolTracker.SeenUnit>)=SharedPoolTracker.predict(profile,setOf("me","opp"),listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList()),SharedPoolTracker.PlayerSight("opp",1000,true,units)),SharedPoolTracker.ShopSight(1000,true,emptyList()),SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000).predictions.single().chanceAtLeastOneInFiveSlots
  assertTrue(odds(emptyList())>odds(listOf(SharedPoolTracker.SeenUnit("A",2,.99f))))
 }
 @Test fun unknownChampionIsNotAssignedInventedPoolData() {
  val r=SharedPoolTracker.predict(profile,setOf("me"),listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),SharedPoolTracker.ShopSight(1000,true,emptyList()),SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("unknown"),1000)
  assertTrue(r.isComplete); assertTrue(r.predictions.isEmpty())
 }

 @Test fun partialSightReportsOnlyConfirmedHoldingsAndUpperBound() {
  val r = SharedPoolTracker.predict(
   profile,setOf("me","opp"),
   listOf(
    SharedPoolTracker.PlayerSight("me",1000,true,emptyList()),
    SharedPoolTracker.PlayerSight("opp",1000,false,listOf(SharedPoolTracker.SeenUnit("A",2,.99f)))
   ),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000
  )
  assertFalse(r.isComplete)
  assertTrue(r.predictions.isEmpty())
  assertEquals(3,r.confirmedObservedCopies["A"])
  assertEquals(26,r.maximumPossibleRemainingCopies["A"])
 }
 @Test fun lockedChampionIsExcludedUntilItEntersThisMatchPool() {
  val unlockedProfile = SharedPoolTracker.PoolProfile(
   "S19",mapOf(1 to 29),mapOf(1 to setOf("A","B","LOCKED")),setOf("LOCKED"),
   productId = GameDataIdentity.PRODUCT_JCC_CN, region = "CN", gamePatch = "19.2d", locale = "zh_CN", sourceRef = "unit-test-fixture", verifiedForTarget = true
  )
  val noUnlockState = SharedPoolTracker.predict(
   unlockedProfile,setOf("me"),
   listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A","LOCKED"),1000
  )
  assertFalse(noUnlockState.isComplete)
  assertTrue(noUnlockState.predictions.isEmpty())
  val unlocked = SharedPoolTracker.predict(
   unlockedProfile,setOf("me"),
   listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A","LOCKED"),1000,
   availableChampionIds=setOf("A","B","LOCKED")
  )
  assertTrue(unlocked.isComplete)
  assertEquals(setOf("A","LOCKED"),unlocked.predictions.map { it.championId }.toSet())
 }


 @Test fun lowObservationQualityCannotProduceExactOdds() {
  val r = SharedPoolTracker.predict(
   profile,setOf("me"),
   listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList(),observationConfidence=.4f)),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000
  )
  assertFalse(r.isComplete)
  assertTrue(r.predictions.isEmpty())
 }
 @Test fun fiveSlotChanceUsesWithoutReplacementWithinTheCostPool() {
  val r = SharedPoolTracker.predict(
   profile,setOf("me"),
   listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000
  )
  val expectedNoHit = (0 until 5).fold(1.0) { acc, i -> acc * (29.0 - i) / (58.0 - i) }
  assertEquals((1.0 - expectedNoHit).toFloat(),r.predictions.single().chanceAtLeastOneInFiveSlots,0.00001f)
 }

 @Test fun missingTargetCostOddsBlocksExactPrediction() {
  val r = SharedPoolTracker.predict(
   profile,setOf("me"),
   listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(2 to 1f)),setOf("A"),1000
  )
  assertFalse(r.isComplete)
  assertTrue(r.predictions.isEmpty())
  assertTrue(r.explanation.contains("缺少目标弈子费用档位概率"))
 }

 @Test fun lockedUnitsDoNotDiluteAvailableTierPool() {
  val p = SharedPoolTracker.PoolProfile(
   "S19",mapOf(1 to 29),mapOf(1 to setOf("A","B","LOCKED")),setOf("LOCKED"),
   productId = GameDataIdentity.PRODUCT_JCC_CN, region = "CN", gamePatch = "19.2d", locale = "zh_CN", sourceRef = "unit-test-fixture", verifiedForTarget = true
  )
  val r = SharedPoolTracker.predict(
   p,setOf("me"),
   listOf(SharedPoolTracker.PlayerSight("me",1000,true,emptyList())),
   SharedPoolTracker.ShopSight(1000,true,emptyList()),
   SharedPoolTracker.verifiedOdds(mapOf(1 to 1f)),setOf("A"),1000,
   availableChampionIds=setOf("A","B")
  )
  assertEquals(58,r.predictions.single().remainingTierPool)
 }

}
