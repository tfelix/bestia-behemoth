package net.bestia.worldgen.resource

import net.bestia.worldgen.core.Params
import net.bestia.worldgen.core.ParamsDigest
import net.bestia.worldgen.core.ParamsText

/**
 * How a world's gold is split between deposits. Gold backs the coin, so its total is sized by [GoldEndowment]
 * and this class only decides where it sits: a few big motherlodes, many small veins, and the river gravels.
 *
 * The guaranteed gold deposits ([OreTuning.floorOf]) are the motherlodes. Every other gold site is a vein.
 */
data class GoldParams(

  /**
   * Least lode gold a world holds, in tons, whatever its area. Sized so Genesis (128 km) holds about 15,000
   * ore voxels of lode and placer together; the abundance takes over above about 157 km.
   */
  val minLodeTons: Double = 12.07,

  /** Share of the lode total the motherlodes hold together. The veins split the rest. */
  val motherlodeShare: Double = 0.75,

  /** Smallest vein, in tons: about an afternoon of digging. */
  val minVeinTons: Double = 0.2,

  /** Placer gold as a share of the lode total, spread over every gravel bar the rivers carry it to. */
  val placerShareOfLode: Double = 0.45,

  /** Candidate spacing of the vein pass, as a multiple of `ResourceParams.candidateSpacing`. */
  val veinSpacing: Double = 0.45,

  /**
   * Least distance between a vein and any other deposit, in metres. Far shorter than
   * `ResourceParams.oreSeparation`, because on a small world the other ores' mines leave no ground that far away.
   */
  val veinSeparation: Double = 3_000.0
) : Params {

  init {
    require(minLodeTons > 0.0) { "minLodeTons must be positive, was $minLodeTons" }
    require(motherlodeShare in 0.0..1.0) { "motherlodeShare must be in 0..1, was $motherlodeShare" }
    require(minVeinTons > 0.0) { "minVeinTons must be positive, was $minVeinTons" }
    require(placerShareOfLode >= 0.0) { "placerShareOfLode must not be negative, was $placerShareOfLode" }
    require(veinSpacing > 0.0) { "veinSpacing must be positive, was $veinSpacing" }
    require(veinSeparation > 0.0) { "veinSeparation must be positive, was $veinSeparation" }
  }

  fun overriddenBy(source: ParamsText.ParamsSource): GoldParams {
    return copy(
      minLodeTons = source.double("minLodeTons", minLodeTons),
      motherlodeShare = source.double("motherlodeShare", motherlodeShare),
      minVeinTons = source.double("minVeinTons", minVeinTons),
      placerShareOfLode = source.double("placerShareOfLode", placerShareOfLode),
      veinSpacing = source.double("veinSpacing", veinSpacing),
      veinSeparation = source.double("veinSeparation", veinSeparation)
    )
  }

  override fun digest(): ParamsDigest {
    return ParamsDigest()
      .put("minLodeTons", minLodeTons)
      .put("motherlodeShare", motherlodeShare)
      .put("minVeinTons", minVeinTons)
      .put("placerShareOfLode", placerShareOfLode)
      .put("veinSpacing", veinSpacing)
      .put("veinSeparation", veinSeparation)
  }
}
