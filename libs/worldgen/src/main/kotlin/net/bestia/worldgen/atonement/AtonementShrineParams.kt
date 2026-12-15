package net.bestia.worldgen.atonement

import net.bestia.worldgen.core.Params
import net.bestia.worldgen.core.ParamsDigest
import net.bestia.worldgen.core.ParamsText

/** Tuning for [AtonementShrineStage]. All distances are in metres. */
data class AtonementShrineParams(

  /** How many shrines a world holds. */
  val count: Int = 4,

  /**
   * The spacing the stage first asks for between two shrines.
   *
   * The most remote ground of a world tends to lie in one or two wild corners, so without it all four shrines
   * would stand in the same valley.
   */
  val shrineSpacing: Double = 20_000.0,

  /**
   * The smallest spacing the stage falls back to when a small world has no room for [count] shrines at
   * [shrineSpacing]. It halves the spacing until the shrines fit or it would go below this.
   */
  val minShrineSpacing: Double = 2_500.0,

  /** Radius of the platform the chunk tier builds. Wide enough for a party to stand on. */
  val radius: Double = 12.0,

  /**
   * From a home settlement, whose ward stone protects a field around its arrival point.
   *
   * `EmpyriteSeedParams.homeClearance`'s value and reason.
   */
  val homeClearance: Double = 6_100.0,

  /** From an Empyrite Seed, so a shrine never stands in a Stronghold's 500 m grounds. */
  val seedClearance: Double = 800.0,

  /** From history sites, cave mouths, roads and POIs: what `PoiParams` keeps clear of, for the same reasons. */
  val siteClearance: Double = 400.0,
  val caveClearance: Double = 120.0,
  val roadClearance: Double = 40.0,
  val poiClearance: Double = 300.0,

  /** Metres above sea level a shrine must stand. */
  val freeboard: Double = 12.0,

  /**
   * The steepest kilometre-scale slope a shrine may stand on, as rise over run.
   *
   * A pilgrim has to be able to climb to it. 0.35 is about 19 degrees across a whole cell.
   */
  val maxSlope: Double = 0.35
) : Params {

  init {
    require(count > 0) { "count must be positive, was $count" }
    require(minShrineSpacing > 0.0) { "minShrineSpacing must be positive, was $minShrineSpacing" }
    require(shrineSpacing >= minShrineSpacing) { "shrineSpacing must not be below minShrineSpacing" }
    require(radius > 0.0) { "radius must be positive, was $radius" }
    require(homeClearance >= 0.0 && seedClearance >= 0.0) { "clearances must not be negative" }
    require(siteClearance >= 0.0 && caveClearance >= 0.0) { "clearances must not be negative" }
    require(roadClearance >= 0.0 && poiClearance >= 0.0) { "clearances must not be negative" }
    require(freeboard >= 0.0) { "freeboard must not be negative, was $freeboard" }
    require(maxSlope > 0.0) { "maxSlope must be positive, was $maxSlope" }
  }

  fun overriddenBy(source: ParamsText.ParamsSource): AtonementShrineParams {
    return copy(
      count = source.int("count", count),
      shrineSpacing = source.double("shrineSpacing", shrineSpacing),
      minShrineSpacing = source.double("minShrineSpacing", minShrineSpacing),
      radius = source.double("radius", radius),
      homeClearance = source.double("homeClearance", homeClearance),
      seedClearance = source.double("seedClearance", seedClearance),
      siteClearance = source.double("siteClearance", siteClearance),
      caveClearance = source.double("caveClearance", caveClearance),
      roadClearance = source.double("roadClearance", roadClearance),
      poiClearance = source.double("poiClearance", poiClearance),
      freeboard = source.double("freeboard", freeboard),
      maxSlope = source.double("maxSlope", maxSlope)
    )
  }

  override fun digest(): ParamsDigest {
    return ParamsDigest()
      .put("count", count)
      .put("shrineSpacing", shrineSpacing)
      .put("minShrineSpacing", minShrineSpacing)
      .put("radius", radius)
      .put("homeClearance", homeClearance)
      .put("seedClearance", seedClearance)
      .put("siteClearance", siteClearance)
      .put("caveClearance", caveClearance)
      .put("roadClearance", roadClearance)
      .put("poiClearance", poiClearance)
      .put("freeboard", freeboard)
      .put("maxSlope", maxSlope)
  }
}
