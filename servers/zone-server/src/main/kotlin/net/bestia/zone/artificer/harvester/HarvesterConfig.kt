package net.bestia.zone.artificer.harvester

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Every number a Mana Harvester runs on, in one place so a playtest can tune it from `application.yml`
 * (`artificer.harvester.*`) without touching code. [HarvesterGrowth] holds the formulas that read them.
 *
 * ### How long one crystal takes
 *
 * `seconds = minSeconds + scaleSeconds / density ^ densityExponent`, then `- timeCutPerLevel` per rank. Only the
 * mana in the air decides it, with no cap: about 8 hours on fresh land at density 0.10, 15 minutes at 0.65 (the
 * best start land), and towards [minSeconds] as the density grows without end.
 *
 * ### Which crystal comes out
 *
 * Every crystal starts as a plain Mana Crystal and climbs one tier at a time, each step with
 * `p = climbBase + climbPerRank * rank / 10 + climbPerDensity * min(1, density) + the seed's bonus`, never past the
 * rank's ceiling (`HarvesterGrowth.ceilingTier`). The Primordial Riftborn Crystal is no step: a harvester of rank 10
 * on a full field (density [riftbornMinDensity] and up) rolls [riftbornChance] for it first.
 *
 * ### What it takes from the land
 *
 * Each crystal draws [drainMotes] motes for a plain Mana Crystal, doubling with every tier above it, spread over
 * [drainRadiusMetres]. A mote is a thousandth of density on one 128 m cell. The aim is that one harvester running
 * all day on high land lowers its own surroundings by about a tenth; several in one valley drain it clearly.
 */
@ConfigurationProperties("artificer.harvester")
data class HarvesterConfig(
  /** Mana dust the input holds, of one kind at a time. */
  val inputCapacity: Int = 20,

  /** Crystals the tray holds, over every tier. A full tray stops the harvester. */
  val trayCapacity: Int = 20,

  /** The floor a crystal takes on land with endless mana. */
  val minSeconds: Double = 10.0,

  /** The time on land of density 1.0, above [minSeconds]. */
  val scaleSeconds: Double = 400.0,

  /** How steeply thinner land slows it. With 400 s, 1.86 puts density 0.10 at ~8 h and 0.65 at ~15 min. */
  val densityExponent: Double = 1.86,

  /** Below this density the harvester stands still: there is nothing to draw. */
  val minDensity: Double = 0.02,

  /** Share of the time each rank cuts off: 5 % a rank, half at rank 10. */
  val timeCutPerLevel: Double = 0.05,

  /** Chance per rank of a second crystal of the same tier: 3 % a rank. */
  val bonusChancePerLevel: Double = 0.03,

  val climbBase: Double = 0.15,
  val climbPerRank: Double = 0.25,
  val climbPerDensity: Double = 0.25,

  /** What a purer seed adds to every step up, by its `items.yml` identifier. Plain mana essence adds nothing. */
  val seedBonus: Map<String, Double> = mapOf("mana_essence" to 0.0, "pure_mana_essence" to 0.05, "mana_concentrate" to 0.10),

  val riftbornMinDensity: Double = 1.0,
  val riftbornChance: Double = 0.0015,

  /** Motes a plain Mana Crystal draws out of the land; every tier above doubles it. */
  val drainMotes: Double = 0.6,

  val drainRadiusMetres: Double = 128.0,
)
