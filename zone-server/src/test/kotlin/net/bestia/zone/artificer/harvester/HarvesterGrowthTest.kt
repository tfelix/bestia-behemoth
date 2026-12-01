package net.bestia.zone.artificer.harvester

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HarvesterGrowthTest {

  private val config = HarvesterConfig()
  private val growth = HarvesterGrowth(config)

  @Test
  fun `the mana in the air alone sets the time, about 8 hours on fresh land and 15 minutes on the best start land`() {
    val freshLand = growth.secondsPerCrystal(density = 0.10, rank = 1)!! / (1 - config.timeCutPerLevel)
    val bestStartLand = growth.secondsPerCrystal(density = 0.65, rank = 1)!! / (1 - config.timeCutPerLevel)

    assertTrue(freshLand in 7.5 * 3600..8.5 * 3600, "fresh land took ${freshLand / 3600} h")
    assertTrue(bestStartLand in 13.0 * 60..17.0 * 60, "the best start land took ${bestStartLand / 60} min")
  }

  @Test
  fun `endless mana converges on the floor, and too little mana draws nothing`() {
    val endless = growth.secondsPerCrystal(density = 1_000.0, rank = 1)!! / (1 - config.timeCutPerLevel)

    assertTrue(endless in config.minSeconds..config.minSeconds + 1.0, "endless mana took $endless s")
    assertNull(growth.secondsPerCrystal(density = config.minDensity / 2, rank = 1))
  }

  @Test
  fun `each rank cuts 5 percent of the time, half at rank 10`() {
    val rank1 = growth.secondsPerCrystal(0.65, rank = 1)!!
    val rank10 = growth.secondsPerCrystal(0.65, rank = 10)!!

    assertEquals(0.5 / 0.95, rank10 / rank1, 1e-9)
  }

  @Test
  fun `the rank caps the tier at Blue, Yellow, Red, Blackstar and Eternity`() {
    assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 4, 5, 5), (1..10).map(HarvesterGrowth::ceilingTier))
  }

  @Test
  fun `the step chance follows rank, density and seed`() {
    assertEquals(0.20, growth.climbChance(rank = 1, density = 0.1, seed = "mana_essence"), 1e-9)
    assertEquals(0.65, growth.climbChance(rank = 10, density = 1.0, seed = "mana_essence"), 1e-9)
    assertEquals(0.75, growth.climbChance(rank = 10, density = 3.0, seed = "mana_concentrate"), 1e-9)
  }

  @Test
  fun `a roll never passes the ceiling, and a sure climb reaches it`() {
    val alwaysClimbs = object : Random() {
      override fun nextDouble() = 0.5
    }
    val sureGrowth = HarvesterGrowth(config.copy(climbBase = 1.0, riftbornChance = 0.0))

    assertEquals(1, sureGrowth.rollTier(alwaysClimbs, rank = 2, density = 0.1, seed = "mana_essence"))
    assertEquals(5, sureGrowth.rollTier(alwaysClimbs, rank = 10, density = 5.0, seed = "mana_essence"))
  }

  @Test
  fun `a Riftborn comes only from rank 10 on a full field, at about 0_15 percent`() {
    val lucky = object : Random() {
      override fun nextDouble() = 0.0001
    }

    assertEquals(HarvesterGrowth.RIFTBORN, growth.rollTier(lucky, rank = 10, density = 1.0, seed = "mana_essence"))
    assertTrue(growth.rollTier(lucky, rank = 9, density = 5.0, seed = "mana_essence") < HarvesterGrowth.RIFTBORN)
    assertTrue(growth.rollTier(lucky, rank = 10, density = 0.9, seed = "mana_essence") < HarvesterGrowth.RIFTBORN)

    val random = Random(7)
    val riftborn = (1..200_000).count { growth.rollTier(random, 10, 1.0, "mana_essence") == HarvesterGrowth.RIFTBORN }
    assertTrue(riftborn in 200..400, "$riftborn Riftborn in 200,000")
  }

  @Test
  fun `each tier above a plain crystal takes twice the mana`() {
    assertEquals(config.drainMotes, growth.motesOf(0), 1e-9)
    assertEquals(config.drainMotes * 32, growth.motesOf(5), 1e-9)
  }

  @Test
  fun `one harvester at level 1 and one more at 4, 7 and 10`() {
    assertEquals(listOf(0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 4), (0..10).map(ManaHarvesterSkill::harvestersAllowedAt))
  }
}
