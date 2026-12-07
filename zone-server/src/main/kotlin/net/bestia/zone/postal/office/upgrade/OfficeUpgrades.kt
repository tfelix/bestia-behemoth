package net.bestia.zone.postal.office.upgrade

import net.bestia.zone.settlement.TownLevel

/**
 * What raising a player town's post office costs, step by step. The gold is paid in like the materials and goes
 * back to the world reserve. See the office levels on the postal page of the design docs.
 */
object OfficeUpgrades {

  /** One step up: what goes in by item identifier, the work it takes and the town level it needs. */
  data class Step(val toLevel: Int, val materials: Map<String, Int>, val workSeconds: Float, val needs: TownLevel)

  const val COIN = "gold_coin"

  private val STEPS = listOf(
    Step(
      toLevel = 2,
      materials = mapOf("log" to 40, "loose_stone" to 30, "iron_ingot" to 10, COIN to 5_000),
      workSeconds = 60 * 60f,
      needs = TownLevel.TOWN,
    ),
    Step(
      toLevel = 3,
      materials = mapOf(
        "log" to 60, "loose_stone" to 40, "iron_ingot" to 20, "copper_ingot" to 20, "glass" to 20, COIN to 20_000,
      ),
      workSeconds = 120 * 60f,
      needs = TownLevel.CITY,
    ),
  )

  /** The step after [upgrades] steps, or null at the top. */
  fun next(upgrades: Int): Step? = STEPS.getOrNull(upgrades)

  /** A player office at the top level makes freight cheaper, as a funded generated office does. */
  const val TOP_LEVEL_FREIGHT_FACTOR = 0.85
}
