package net.bestia.worldgen.voxel

import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.coast.ShoreKind
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.LayerStore
import net.bestia.worldgen.core.ScopedLayerStore
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.fields.Noise
import kotlin.math.exp
import kotlin.math.floor

/**
 * The surface properties a column needs in order to be materialised: biome, soil depth, water level and
 * temperature, read from the world rasters at full world-space precision.
 *
 * The interesting part is [biomeAt]. Biome is a categorical raster on kilometre cells, and a nearest-cell
 * lookup would put dead straight, axis-aligned biome boundaries into the voxel world - a kilometre-long
 * ruler-straight edge between forest and desert, which is about the most artificial thing terrain can do.
 * Sampling at a position displaced by a smooth noise field breaks those edges into an irregular
 * transition without needing a blend between categories that cannot be blended, and it stays a pure
 * function of world position, so two chunks either side of a border still agree.
 *
 * **One displacement was not enough, and only at the scale it had no octaves at.** A kilometre warp bends an edge
 * over kilometres; over the 150 m a player sees, the same edge is a smooth curve indistinguishable from a ruler
 * line, and `probe -Pedges` measured half of all biome edges within 2 m of one. So [biomeAt] displaces three
 * times, at three scales - see [frayed].
 *
 * The same failure has a second form wherever a cover rule compares a bilinear kilometre field against a
 * constant: the contour is all but straight inside every cell. The snow line, the cold shore and lake ice did
 * that nine times in ten; [coverTemperatureAt] is their fix, and [isBlightedAt] ranks its field for the same
 * reason.
 */
class SurfaceSampler(
  private val biome: IntLayer,
  private val soilDepth: FloatLayer,
  private val waterLevel: FloatLayer,
  private val lakeId: IntLayer,
  private val temperature: FloatLayer,
  seed: Long,
  private val seaLevel: Double = 0.0,
  /** Amplitude of the biome-boundary dither in metres. Roughly how ragged a transition looks. */
  private val boundaryJitter: Double = 420.0,

  /**
   * Scale on the two finer boundary warps, 1 in every real world. Zero turns them off, which is what a test
   * measuring their effect compares against; see [frayed].
   */
  private val edgeFray: Double = 1.0,

  /**
   * The runner-up biome and how clearly it lost, for the transition dither. Optional together: a partial
   * pipeline that stops before [net.bestia.worldgen.bio.BiomeStage] has neither, and the sampler then behaves
   * exactly as it did before the pair existed.
   */
  private val secondaryBiome: IntLayer? = null,
  private val biomeConfidence: FloatLayer? = null,

  /**
   * The mana field and the corruption derived from it, or null on a pipeline that has not run them.
   *
   * Optional for the same reason [secondaryBiome] and [biomeConfidence] are a pair - but here the null is
   * load bearing rather than defensive. `bio/VegetationStage` builds a sampler through the
   * [ScopedLayerStore] overload and runs **before** the corruption stage, so it cannot see this layer and
   * must not have to declare a dependency on a stage it does not need. Only the [LayerStore] overload, which
   * `StandardWorld.assemble` calls once the whole world tier has run, supplies them.
   *
   * The consequence is worth stating: `CANOPY_COVER` is computed before corruption exists, so a corrupted
   * wood keeps its trees and they come out blighted rather than gone. Killing them is the runtime
   * vegetation simulation's job, not the map's.
   */
  private val manaPotential: FloatLayer? = null,
  private val corruption: FloatLayer? = null
) {

  private val jitterSeed = GenRng.mix64(seed xor JITTER_SALT)
  private val edgeSeed = GenRng.mix64(seed xor EDGE_SALT)
  private val fraySeed = GenRng.mix64(seed xor FRAY_SALT)
  private val coverSeed = GenRng.mix64(seed xor COVER_SALT)
  private val ditherSeed = GenRng.mix64(seed xor DITHER_SALT)
  private val blightSeed = GenRng.mix64(seed xor BLIGHT_SALT)
  private val shoreSeed = GenRng.mix64(seed xor SHORE_SALT)
  private val bareSeed = GenRng.mix64(seed xor BARE_SALT)
  private val bareWarpSeed = GenRng.mix64(seed xor BARE_WARP_SALT)
  private val bareRimSeed = GenRng.mix64(seed xor BARE_RIM_SALT)

  /**
   * Which biome covers this column.
   *
   * Two mechanisms, and they do different jobs. The **warp** displaces the lookup position by a smooth noise
   * field, which makes the boundary itself irregular rather than a kilometre-long axis-aligned ruler edge.
   * The **dither** then lets the runner-up biome win individual columns near that boundary in proportion to
   * how narrowly it lost, which makes the two interpenetrate instead of meeting along a line - the difference
   * between a crisp coastline-shaped border and an ecotone.
   *
   * Dithering rather than blending, because these are categories: there is no biome half way between taiga and
   * tundra, and `BlockType` cannot be interpolated either. The classifier's own KDoc has always described this
   * as the intended use of the confidence value.
   *
   * **Coherent patches, not a per-column coin flip, and this was measured rather than chosen.** The first
   * implementation hashed the quantised world position exactly as the ruin rubble scatter does - seam-free,
   * exactly proportional, and wrong to look at. `probe -Px=38500 -Py=48500` on the reference world went from a
   * uniform 48 m patch of gravel to a 50/50 checkerboard of gravel and grass over the whole window, every test
   * still passing. At a metre per voxel that reads as display noise rather than as ground.
   *
   * The fix was a smooth noise field in place of the hash, so the mixing arrives as patches a few metres across
   * - the shape a real ecotone has - rather than as speckle. The field is a pure function of world position, so
   * the seam-free property the hash had is kept: two chunks either side of a border evaluate the same noise and
   * agree column for column. That property is what the chunk seam check cannot catch, since it compares heights
   * rather than blocks.
   *
   * **The weight is a share because [LayerId.BIOME_CONFIDENCE] is a percentile rank**, which it was not when
   * this was written. The classifier's raw `1 - sqrt(best/second)` ranks transitional cells correctly and is not
   * a fraction of anything - fourteen prototypes in seven dimensions put the nearest and second-nearest
   * distances close together, so it measured 0.069 at the median and 0.361 at the 95th percentile. This method
   * compensated with a cutoff, and the compensation is gone: `BiomeStage` ranks the layer against the world's
   * own distribution, so `1 - clarity` is a share by construction and needs no rescaling. See
   * `BiomeStage.rankConfidence` for the measurement that killed the cutoff - at 0.2 it was excluding only 13%
   * of runner-up cells while handing the median cell 14% of its ground.
   *
   * Area fractions of the runner-up, measured with `probe --ecotone`: a perfect tie gives half the ground, the
   * median cell about 8%, and a confident cell effectively none. Half at a perfect tie is the one exact point in
   * it - two prototypes that scored identically have equal claim, and neither has a claim on *more* than half.
   */
  fun biomeAt(worldX: Double, worldY: Double): Biome {
    val coarse = Noise.warp(
      jitterSeed, worldX, worldY, boundaryJitter, 1.0 / JITTER_WAVELENGTH, JITTER_OCTAVES
    )
    val displaced = frayed(coarse[0], coarse[1])
    val winner = Biome.entries[biome.sampleNearest(displaced[0], displaced[1])]

    val secondary = secondaryBiome ?: return winner
    val confidence = biomeConfidence ?: return winner

    // `getOrNull` and a null branch, not an indexed read: this layer carries the NO_SECONDARY sentinel for
    // a cell that had no runner-up, and there is nothing to blend towards there.
    val runnerUp = Biome.entries.getOrNull(secondary.sampleNearest(displaced[0], displaced[1]))
      ?: return winner

    // Bilinear on the confidence, so the mixing zone's *width* varies smoothly rather than stepping at the
    // kilometre grid - a dither whose probability is a staircase draws the staircase.
    val clarity = confidence.sampleBilinear(displaced[0], displaced[1]).coerceIn(0.0, 1.0)
    val ambiguity = 1.0 - clarity
    if (ambiguity <= 0.0) return winner

    // Half the field lies below its own midpoint, so an ambiguity of 1 - a dead tie - splits the ground evenly.
    // Below that the area falls away faster than the threshold does, which is what keeps the mixing local.
    val threshold = 0.5 * ambiguity
    val patch = (Noise.fbm(ditherSeed, worldX / PATCH_WAVELENGTH, worldY / PATCH_WAVELENGTH, 1) + 1.0) / 2.0

    return if (patch < threshold) runnerUp else winner
  }

  /**
   * The biome lookup position after the coarse warp, moved again at the scales that warp has no octaves at.
   *
   * - **The edge's shape**, [EDGE_WAVELENGTH]: a warp that bends the boundary over the tens to hundreds of metres
   *   a player looks along, where the kilometre warp leaves it straight.
   * - **The fray**: each column reads either its own position or one [FRAY_REACH] metres to either side of it,
   *   a third of the ground each, chosen by a patch field. In a cell's interior all three name the same biome and
   *   nothing changes. Within reach of an edge one of the two always lies across it, so a third of the patches
   *   there come out the neighbour - on **both** sides. The confidence dither cannot do that: a cell's runner-up
   *   is its nearest rival in climate, not the biome next door, so across most edges one side mixes and the other
   *   never does.
   *
   * **The fray picks among positions rather than warping to one**, and that was measured. A warp strong enough to
   * throw ground across a line folds, and a fold draws filaments: `probe` at L5 496 465 showed dry slivers a metre
   * wide and fifteen long running into the grass. Choosing whole patches keeps the islands the shape of the
   * patch field - blobs - which is the shape an ecotone has.
   *
   * Both are pure functions of world position, and tens of metres against kilometre cells, so they reshape only
   * the ground near an edge.
   */
  private fun frayed(x: Double, y: Double): DoubleArray {
    if (edgeFray <= 0.0) return doubleArrayOf(x, y)
    val shaped = Noise.warp(edgeSeed, x, y, EDGE_AMPLITUDE * edgeFray, 1.0 / EDGE_WAVELENGTH, EDGE_OCTAVES)

    val patch = rankOf(Noise.fbm(fraySeed, x / FRAY_PATCH_WAVELENGTH, y / FRAY_PATCH_WAVELENGTH, FRAY_OCTAVES))
    if (patch in FRAY_THIRD..(1.0 - FRAY_THIRD)) return shaped

    // The offset is a smooth field, so how far the fray reaches - and which way across the edge each third
    // looks - wanders along a boundary rather than being one constant band.
    val reach = Noise.warp(
      fraySeed xor REACH_SALT, x, y, FRAY_REACH * edgeFray, 1.0 / FRAY_REACH_WAVELENGTH, FRAY_OCTAVES
    )
    val sign = if (patch < FRAY_THIRD) 1.0 else -1.0
    return doubleArrayOf(shaped[0] + sign * (reach[0] - x), shaped[1] + sign * (reach[1] - y))
  }

  fun soilDepthAt(worldX: Double, worldY: Double): Double =
    soilDepth.sampleBilinear(worldX, worldY).coerceAtLeast(0.0)

  /** The mana potential here, a rank from 0 to 1, or 0 on a pipeline without the mana stage. */
  fun potentialAt(worldX: Double, worldY: Double): Double =
    manaPotential?.sampleBilinear(worldX, worldY)?.coerceIn(0.0, 1.0) ?: 0.0

  /** How far the land here has gone over, 0 to 1, or 0 on a pipeline without the corruption stage. */
  fun corruptionAt(worldX: Double, worldY: Double): Double =
    corruption?.sampleBilinear(worldX, worldY)?.coerceIn(0.0, 1.0) ?: 0.0

  /**
   * Whether this column's cover comes out blighted.
   *
   * **A dithered decision, not a threshold on the sampled value**, and the reason is the one [biomeAt]
   * already learned: `CORRUPTION` is a kilometre raster, so comparing a bicubic sample of it against a
   * constant draws a smooth contour line across the ground. At a metre per voxel that reads as a painted
   * edge - the one thing no natural boundary has.
   *
   * The recipe is [biomeAt]'s, with the third ingredient that cannot be skipped: a smooth patch field, a
   * cutoff in it, and a **decision unit larger than a voxel**. The patch field is what supplies the third -
   * a per-column hash would give a 50/50 speckle of blighted and clean over the whole transition, which is
   * the failure `BiomeDitherTest` was written for.
   *
   * [BLIGHT_PATCH_WAVELENGTH] is deliberately coarser than [PATCH_WAVELENGTH]: an ecotone is a spray of
   * individual plants and blight is the ground itself going over, so it wants patches a player reads as
   * ground rather than as texture.
   */
  fun isBlightedAt(worldX: Double, worldY: Double): Boolean {
    val severity = corruptionAt(worldX, worldY)
    if (severity <= 0.0) return false
    if (severity >= 1.0) return true

    // Ranked, as [shorePatchAt] explains. The raw field crowds around a half, so compared against the severity
    // directly almost nothing went over below 0.4 and almost everything above 0.6: the dither collapsed back
    // into a contour of the corruption raster, which is the line it was written to remove.
    val patch = rankOf(Noise.fbm(
      blightSeed, worldX / BLIGHT_PATCH_WAVELENGTH, worldY / BLIGHT_PATCH_WAVELENGTH, BLIGHT_OCTAVES
    ))

    return patch < severity
  }

  /**
   * What the shore puts on this column, or null where the column is not a shore and the ordinary cap answers.
   *
   * **This exists because two of the cover rules were isolines of elevation.** `SurfaceCover.cap` changes
   * material exactly at the waterline and again exactly sixty metres below it, and both of those are a
   * comparison against a constant on a smooth height field - which draws a clean curve across the ground in a
   * world where nothing else has one. [isBlightedAt] already names the failure and the cure; this is the same
   * cure applied to the two places the cure was never applied.
   *
   * Three bands, and only the two boundaries are softened. Away from them the ordinary cap is already right,
   * so this answers null and nothing is duplicated.
   *
   * **The dry strand is a rise, not a width, and that is what makes the beach follow the land.** Sand survives
   * up to [BEACH_RISE] metres *above* the waterline, so on a flat coast that is a couple of hundred metres of
   * beach and on a steep one a few metres, out of one constant and with no slope term in it at all. A width in
   * metres would have needed the slope measured, divided by, and clamped - and would still have drawn a beach
   * of even width around a headland, which is the thing a real one never does.
   *
   * @param heightAboveWater metres this column's surface stands above the water over it; negative when submerged
   * @param steepness the one-voxel surface gradient, which is what decides whether this is a shore at all
   */
  fun shoreCoverAt(
    worldX: Double,
    worldY: Double,
    heightAboveWater: Double,
    steepness: Double,
    temperature: Double
  ): BlockType? {
    // Too steep to hold loose material: this is a cliff, and the materialiser's own bare-rock rule shows the bed
    // that is exposed there. Sand piled on a sea cliff is the artefact this guard exists to refuse.
    if (steepness >= CLIFF_GRADIENT) return null

    if (heightAboveWater >= 0.0) {
      val rise = beachRise(steepness)
      if (heightAboveWater >= rise) return null

      // The dry strand. Falls away with height rather than stopping at one, so the landward edge is a scatter of
      // sand into the cover behind it rather than a second line drawn parallel to the first.
      val share = 1.0 - heightAboveWater / rise
      if (shorePatchAt(worldX, worldY) >= share) return null

      return if (steepness < SAND_GRADIENT) SurfaceCover.shoreMaterial(temperature) else BlockType.GRAVEL
    }

    // The bed. Only the band around the deep-water boundary is answered; the shallows either side of it are
    // already sand or already mud and the cap says so.
    val fromBoundary = -heightAboveWater - SurfaceCover.DEEP_WATER
    if (fromBoundary <= -DEEP_BAND || fromBoundary >= DEEP_BAND) return null

    // Half way down the band is an even mix, which is the one exact point in it: the boundary itself is where
    // neither material has a claim on more of the ground than the other.
    val muddiness = 0.5 + 0.5 * fromBoundary / DEEP_BAND

    return if (shorePatchAt(worldX, worldY) < muddiness) BlockType.MUD
    else SurfaceCover.shoreMaterial(temperature)
  }

  /**
   * How far above the water the strand reaches on ground of this steepness, in metres.
   *
   * The rise is what sets the horizontal width, through the slope it is divided by - so most of the shape comes
   * out of one constant. The two bounds are what stop that being the whole story:
   *
   * - **[MAX_BEACH_WIDTH] caps it**, because this rule keys on height above the *local water surface* and has no
   *   notion of how far away the water actually is. Without the cap, ground lying a metre above sea level and
   *   kilometres inland - which this generator does produce, its coastal shelf sits within about twenty metres
   *   of sea level for two to four kilometres - would come out as beach all the way. Proximity is what a
   *   coastline in the vector tier would supply; until there is one, the cap is the honest bound.
   * - **[MIN_BEACH_RISE] floors it**, because on ground with no slope at all a width means nothing and the
   *   product would be zero. Flat ground gets a strand wherever it is within that of the water, which is what
   *   a flat shore looks like.
   */
  private fun beachRise(steepness: Double): Double {
    val full = if (steepness < SAND_GRADIENT) BEACH_RISE else BEACH_RISE * SHINGLE_RISE_SHARE
    return (MAX_BEACH_WIDTH * steepness).coerceIn(MIN_BEACH_RISE, full)
  }

  /**
   * The shore's own patch field, as a **rank** between 0 and 1 rather than as the raw noise.
   *
   * Its own salt so the strand does not land on the biome dither's patches or the blight's, and a wavelength
   * between theirs: a strand line is deposited material rather than individual plants winning individual metres,
   * so it wants a coarser grain than an ecotone, and it is not the ground itself going over, so it wants a finer
   * one than blight.
   *
   * **The rank is the part that makes the dither a dither.** `Noise.fbm` normalises its *bound* to `[-1, 1]`, not
   * its distribution: gradient noise rarely approaches that bound and summing octaves concentrates it further, so
   * `(fbm + 1) / 2` is a bell around a half and not a uniform field. Measured over 202 500 samples of this exact
   * field: mean 0.500, standard deviation 0.113, with the 5th and 95th percentiles at 0.311 and 0.688 - the
   * middle third of the range and nothing outside it. Compared against a share directly, a threshold of 0.75 then
   * admits 99% of the ground and 0.25 admits 1%, so the transition collapses back into a line at half the
   * strand's height. **A dither whose field is not uniform draws the edge it was meant to remove.**
   *
   * A logistic at 1.702 standard deviations approximates the normal CDF to about a hundredth, and 1.702 / 0.113
   * is [PATCH_RANK_SCALE] - so the constant below is the measurement rather than a tuned number. This is the
   * missing step in the recipe `biomeAt` describes: that one is handed a percentile rank by `BiomeStage` and says
   * so ("a rank is uniform, so `1 - rank` is already a share"). `isBlightedAt` and `coverTemperatureAt` rank their
   * fields the same way, for the same reason.
   */
  private fun shorePatchAt(worldX: Double, worldY: Double): Double {
    val raw = (Noise.fbm(
      shoreSeed, worldX / SHORE_PATCH_WAVELENGTH, worldY / SHORE_PATCH_WAVELENGTH, SHORE_OCTAVES
    ) + 1.0) / 2.0

    return 1.0 / (1.0 + exp(-PATCH_RANK_SCALE * (raw - 0.5)))
  }

  /**
   * Whether the turf on this column has worn through to the earth under it.
   *
   * Two fields at two scales. The coarse one draws the patch - warped, so its outline is not a noise blob. Across
   * a wide rim around its core a fine field decides, and the chance of earth rises with the square of the way in:
   * the outer rim is turf with the odd clump of earth, the inner rim earth with tufts of turf left on it. The
   * client grows grass by how much turf surrounds each vertex, so the rim comes out as grass thinning out.
   *
   * Both fields are ranked, as in [shorePatchAt]. A raw fbm crowds around 0.5, so comparing the fine field against
   * the rim's ramp unranked switches at one depth into the rim, and draws the clean edge this rim is meant to blur.
   */
  fun isBarePatchAt(worldX: Double, worldY: Double): Boolean {
    val warped = Noise.warp(bareWarpSeed, worldX, worldY, BARE_WARP_METRES, 1.0 / BARE_PATCH_WAVELENGTH)
    val patch = rankOf(Noise.fbm(
      bareSeed, warped[0] / BARE_PATCH_WAVELENGTH, warped[1] / BARE_PATCH_WAVELENGTH, BARE_OCTAVES
    ))

    if (patch < BARE_RIM_FROM) return false
    if (patch >= BARE_CORE_FROM) return true

    val intoRim = (patch - BARE_RIM_FROM) / (BARE_CORE_FROM - BARE_RIM_FROM)
    val clump = rankOf(Noise.fbm(
      bareRimSeed, worldX / BARE_RIM_WAVELENGTH, worldY / BARE_RIM_WAVELENGTH, BARE_OCTAVES
    ))

    return clump < intoRim * intoRim
  }

  /** An fbm value as a share of the ground below it, near enough; see [shorePatchAt]. */
  private fun rankOf(fbm: Double): Double = 1.0 / (1.0 + exp(-PATCH_RANK_SCALE * ((fbm + 1.0) / 2.0 - 0.5)))

  fun temperatureAt(worldX: Double, worldY: Double): Double =
    temperature.sampleBilinear(worldX, worldY)

  /**
   * The temperature the surface cover is decided at: what [SurfaceCover.cap], [SurfaceCover.shoreMaterial] and
   * the materialiser's ice compare against their thresholds. Every caller deciding what a column is made of
   * reads this one rather than [temperatureAt], so the materialiser and the prop vetoes agree about it.
   *
   * **The raster plus a patch offset of up to [COVER_BAND] degrees either way**, which turns every threshold on it
   * into a dither without any of them knowing. With the offset uniform over `±band`, `t + offset < threshold`
   * holds with probability `(threshold - t) / 2 band + 1/2` - a ramp from none to all across the band, the same
   * recipe [isBlightedAt] uses, and the offset has to be ranked for the same reason [shorePatchAt] gives.
   *
   * Without it the snow line, the sand-to-shingle change on a cold coast and the edge of lake ice were contours of
   * a bilinear kilometre field - straight inside every cell, and `probe -Pedges` found them within 2 m of a ruler
   * nine times in ten. One field for all three rather than a salt each, because they are one fact about the
   * ground: a cold patch is cold for the snow on it and for the pond beside it alike.
   *
   * Not for anything but cover. A spawn's climate or a weather roll wants the honest raster, [temperatureAt].
   */
  fun coverTemperatureAt(worldX: Double, worldY: Double): Double {
    val patch = rankOf(Noise.fbm(
      coverSeed, worldX / COVER_PATCH_WAVELENGTH, worldY / COVER_PATCH_WAVELENGTH, COVER_OCTAVES
    ))
    return temperatureAt(worldX, worldY) + COVER_BAND * (2.0 * patch - 1.0)
  }

  /**
   * Elevation of the standing water surface over this column.
   *
   * Constant per water body rather than interpolated, because a lake's surface is level: the shoreline comes out
   * of the *terrain* crossing a flat plane. The plane reaches one cell past the lake's own cells, whose edge is a
   * kilometre staircase and would cut the water off as a sheer wall. No further: the priority-flood leaves every cell
   * beside a lake at the lake's level or above, give or take the detail noise.
   *
   * Sea level is the default everywhere else, which costs nothing: a column whose surface is above it
   * simply never fills.
   */
  fun waterLevelAt(worldX: Double, worldY: Double): Double = standingWaterAt(lakeId, waterLevel, seaLevel, worldX, worldY)

  companion object {

    /**
     * [waterLevelAt] from the two layers it reads, for a caller that has no use for the rest of a sampler: the map,
     * which draws its water by the rule the chunks fill it with.
     */
    fun standingWaterAt(lakeId: IntLayer, waterLevel: FloatLayer, seaLevel: Double, worldX: Double, worldY: Double): Double {
      val lake = lakeLevelAt(lakeId, waterLevel, worldX, worldY)
      return if (lake.isNaN()) seaLevel else lake
    }

    /**
     * The level of the raster lake whose water may reach this point, or NaN where none can. The point is under
     * water only if its ground is lower. Never in a cell of the sea, which a lake below sea level may touch by a corner.
     */
    fun lakeLevelAt(lakeId: IntLayer, waterLevel: FloatLayer, worldX: Double, worldY: Double): Double {
      val metres = lakeId.region.resolution.metresPerCell
      val ownX = floor(worldX / metres).toInt()
      val ownY = floor(worldY / metres).toInt()
      val isSea = lakeId[ownX, ownY] == 0 && !waterLevel[ownX, ownY].isNaN()
      if (isSea) return Double.NaN

      val x0 = floor(worldX / metres - 0.5).toInt()
      val y0 = floor(worldY / metres - 0.5).toInt()

      // Of the four cells whose centres surround the point. Two lakes never meet in them: basins are eight-connected.
      for (y in y0..y0 + 1) {
        for (x in x0..x0 + 1) {
          if (lakeId[x, y] != 0) return waterLevel[x, y].toDouble()
        }
      }
      return Double.NaN
    }

    /**
     * The surface of a generated world, from the layers that decide it.
     *
     * A factory for the reason `Stratigraphy.of` is one, and the reason is now load bearing twice over:
     * `VegetationStage` rasterises the canopy from this classifier and the chunk tier plants the trees from
     * it, so the two agree about which ground is forest **only if both build the same object from the same
     * seven layers**. Two call sites each spelling out the list agree until one of them gains an eighth.
     */
    fun of(layers: LayerStore, config: WorldConfig) = SurfaceSampler(
      biome = layers.require(LayerId.BIOME),
      soilDepth = layers.require(LayerId.SOIL_DEPTH),
      waterLevel = layers.require(LayerId.WATER_LEVEL),
      lakeId = layers.require(LayerId.LAKE_ID),
      temperature = layers.require(LayerId.TEMPERATURE),
      seed = config.seed,
      seaLevel = config.seaLevel,
      // The pair that turns a biome boundary into an ecotone; see [biomeAt]. `require`, not an optional read:
      // if the biome stage has run at all it has emitted both, and a silent fallback here would mean the
      // dither quietly not happening.
      secondaryBiome = layers.require(LayerId.BIOME_SECONDARY),
      biomeConfidence = layers.require(LayerId.BIOME_CONFIDENCE),
      // Optional reads, unlike the pair above: a partial pipeline in a test or the viewer legitimately has
      // no mana stage, and the answer there is "nothing is corrupted" rather than a failure.
      manaPotential = layers[LayerId.MANA_POTENTIAL] as? FloatLayer,
      corruption = layers[LayerId.CORRUPTION] as? FloatLayer
    )

    /**
     * The same surface, for a stage rather than for the chunk tier.
     *
     * A second overload rather than a second call site, exactly as `Stratigraphy.of` has: the *list of
     * inputs* is what must stay in step and it is written once above. A stage reads through
     * [ScopedLayerStore], which refuses a layer the stage did not declare - so a caller must depend on
     * climate, hydrology and biomes or it fails loudly here rather than quietly reading a surface that is
     * not there.
     */
    fun of(layers: ScopedLayerStore, config: WorldConfig) = SurfaceSampler(
      biome = layers.int(LayerId.BIOME),
      soilDepth = layers.float(LayerId.SOIL_DEPTH),
      waterLevel = layers.float(LayerId.WATER_LEVEL),
      lakeId = layers.int(LayerId.LAKE_ID),
      temperature = layers.float(LayerId.TEMPERATURE),
      seed = config.seed,
      seaLevel = config.seaLevel,
      secondaryBiome = layers.int(LayerId.BIOME_SECONDARY),
      biomeConfidence = layers.float(LayerId.BIOME_CONFIDENCE)
    )

    private const val JITTER_SALT = 0x2A6C1F953D8E470L
    private const val JITTER_WAVELENGTH = 1_100.0
    private const val JITTER_OCTAVES = 2

    /** Its own salt for each of [frayed]'s two warps, so neither is the coarse warp's field at another scale. */
    private const val EDGE_SALT = 0x5B1E93C07A24D6L
    private const val FRAY_SALT = 0x37D04AE96C15B2L

    /**
     * The edge's shape, in metres. A gradient-noise warp moves about a quarter of its amplitude, so this bends an
     * edge by about forty metres over a hundred and sixty - the scale `probe -Pedges` found straight.
     */
    private const val EDGE_WAVELENGTH = 160.0
    private const val EDGE_AMPLITUDE = 160.0
    private const val EDGE_OCTAVES = 2

    /** Separates the fray's reach field from its patch field, which share [FRAY_SALT]'s seed. */
    private const val REACH_SALT = 0x2D96B1F04E7A3CL

    /**
     * Amplitude of the fray's reach field, in metres. A gradient-noise warp moves about a third of its amplitude
     * as a vector, so the neighbour is looked for about twenty-five metres away: islands reach that far into the
     * other biome, which is about what a player sees as a ragged edge rather than a line.
     */
    private const val FRAY_REACH = 80.0

    /** How quickly the reach wanders along an edge, in metres. */
    private const val FRAY_REACH_WAVELENGTH = 90.0

    /** Fray patches, in metres: near [PATCH_WAVELENGTH], so the fray and the confidence dither read as one ground. */
    private const val FRAY_PATCH_WAVELENGTH = 16.0
    private const val FRAY_OCTAVES = 2

    /** The share of the ground that looks each way across an edge. A third each, so its own position keeps a third. */
    private const val FRAY_THIRD = 1.0 / 3.0

    /** Its own salt, so cold patches do not land on the blight's or the shore's. */
    private const val COVER_SALT = 0x4C8F21D7B03E95L

    /**
     * Half-width in degrees of the band every cover threshold is dithered across; see [coverTemperatureAt].
     *
     * On a mountainside, where the raster falls six degrees a kilometre, this is a mixed zone a couple of hundred
     * metres deep; on a plateau a few hundred more. Either way it is wider than a player sees, so the line itself
     * is never in view.
     */
    private const val COVER_BAND = 0.6

    /** Cold patches about the blight's size: snow lying on ground is the ground, not individual plants. */
    private const val COVER_PATCH_WAVELENGTH = 24.0
    private const val COVER_OCTAVES = 2

    /** Separate from [JITTER_SALT] so the dither is independent of the warp rather than correlated with it. */
    private const val DITHER_SALT = 0x24B7E0C3A159D8L

    /** Its own salt, so blight does not land on the same patches the biome dither does. */
    private const val BLIGHT_SALT = 0x11C7A93E5F260BL

    /**
     * Patch size of the blight dither in metres.
     *
     * Nearly twice [PATCH_WAVELENGTH]. An ecotone is individual plants winning individual metres and reads
     * right at fourteen; corrupted ground is the earth itself going over, and at that scale it came out as
     * speckle rather than as ground.
     */
    private const val BLIGHT_PATCH_WAVELENGTH = 26.0

    /** One octave would band visibly at this wavelength; two is enough to look like ground. */
    private const val BLIGHT_OCTAVES = 2

    /** Its own salt, so the strand does not land on the patches the biome dither or the blight already use. */
    private const val SHORE_SALT = 0x3E90D5B74A2C81L

    /** See [shorePatchAt] for why it sits between the ecotone's grain and the blight's. */
    private const val SHORE_PATCH_WAVELENGTH = 19.0

    private const val SHORE_OCTAVES = 2

    private const val BARE_SALT = 0x6D2E81B4C93F07L
    private const val BARE_WARP_SALT = 0x4A97C3E0D215B8L
    private const val BARE_RIM_SALT = 0x1F5B26A8E7C04DL

    /** Bare patches come out about half this across, the size of a worn spot a herd or a path leaves. */
    private const val BARE_PATCH_WAVELENGTH = 28.0
    private const val BARE_WARP_METRES = 9.0
    private const val BARE_OCTAVES = 2

    /** Clumps of earth in a patch's rim, a metre or two across. */
    private const val BARE_RIM_WAVELENGTH = 3.0

    /**
     * Rank where the rim starts and where the bare core starts. The rim is wide - a quarter of grassland - but
     * only a third of it is earth, so about an eighth of grassland ends up bare.
     */
    const val BARE_RIM_FROM = 0.70
    const val BARE_CORE_FROM = 0.95

    /** 1.702 standard deviations over the measured 0.113. See [shorePatchAt] for the measurement. */
    private const val PATCH_RANK_SCALE = 15.0

    /**
     * Metres of rise over the waterline that a sand beach reaches.
     *
     * About a berm crest, which is what it is meant to be. It sets the *horizontal* width through the slope it
     * is divided by, so a one-percent shore gets two hundred metres of beach and a twenty-percent shore gets
     * ten - see [shoreCoverAt] for why the rule is stated this way round.
     */
    private const val BEACH_RISE = 2.0

    /** Shingle piles steeper and reaches less far. A share rather than its own metre count, so the two move together. */
    private const val SHINGLE_RISE_SHARE = 0.45

    /** The widest strand any shore gets, in metres. See [beachRise] for what it is bounding and why. */
    private const val MAX_BEACH_WIDTH = 120.0

    /** The strand on ground with no measurable slope, in metres. See [beachRise]. */
    private const val MIN_BEACH_RISE = 0.35

    /** Above this the strand is shingle rather than sand: loose sand does not stay on a slope this steep. */
    private const val SAND_GRADIENT = 0.18

    /**
     * Above this there is no strand at all, and the materialiser's bare-rock rule shows the exposed bed.
     *
     * Deliberately `ChunkMaterializer.BARE_ROCK_GRADIENT`'s own value rather than a lower one, so the three
     * regimes are continuous: sand, then shingle, then the rock itself, with no band of ground between them
     * where a coast would come out in turf down to the water.
     */
    private const val CLIFF_GRADIENT = 0.7

    /**
     * Half-width in metres of the band the sand/mud boundary is mixed across.
     *
     * Centred on [SurfaceCover.DEEP_WATER] rather than restating it, so the softened boundary and the hard one
     * it softens cannot drift apart.
     */
    private const val DEEP_BAND = 15.0

    // There was a DITHER_CUTOFF here, and it is worth knowing why it is gone rather than only that it is.
    //
    // It existed to keep the mixing off the whole map, and its KDoc justified 0.2 by saying the value "sits
    // between the 75th and 95th percentile of the measured confidence distribution, so the mixing is confined
    // to roughly the most ambiguous quarter of the world". The percentile was read backwards: a cutoff above
    // the 75th percentile admits everything *below* it, which is seven eighths of the runner-up cells, not a
    // quarter. `probe --ecotone` says 87%.
    //
    // So it was never the bound it claimed to be, and once BIOME_CONFIDENCE became a percentile rank there was
    // nothing left for it to do: a rank is uniform, so `1 - rank` is already a share and the ramp falls off on
    // its own. See [biomeAt].

    /**
     * Patch size of the mixing field in metres, near enough.
     *
     * Chosen for how it looks at a metre per voxel: blobs of about half this across, which is the scale a
     * patch of heath in grassland actually has. The *area* fractions in [biomeAt] do not depend on this - a
     * stationary noise field has the same value distribution at any wavelength - so this is purely the visual
     * grain and can be retuned without moving any of them.
     */
    const val PATCH_WAVELENGTH = 14.0
  }
}

/**
 * Which block a biome puts on top of its soil, and which soil it puts on top of its rock.
 *
 * Kept separate from the materialiser because it is a lookup table with opinions in it, and those are
 * exactly what a designer will want to change. It is the smallest of the several tables in this pipeline
 * that ought to end up in a data file.
 */
object SurfaceCover {

  /*
   * Both functions below dispatch on `when (biome)` with **no `else` branch**, and every biome is listed
   * even where the answer is the common one. That is deliberate and it is the whole reason they were
   * rewritten from a subject-less `when { biome == ... }` with a default at the bottom.
   *
   * A default here is an answer given on behalf of a biome nobody has thought about yet. The failure it
   * produces is not a crash or a blank patch - it is a plausible one. The next biome added to the enum gets
   * dirt under grass, looks entirely correct on the map, and is wrong in the one place nothing checks. The
   * precedent is `TownStructures`, whose `else -> SiteKind.MONUMENT` would have built every new kind of site
   * as a stone obelisk; and it matters more here than it did there, because vegetation now keys on the biome
   * too, so a silently-defaulted cover feeds a silently-defaulted forest.
   *
   * The cost is that adding a biome does not compile until somebody says what it is made of, which is the
   * point. Preserving the old ordering is why `cap` is two passes rather than one: the three bare-ground
   * biomes outranked the snow line and the rest did not.
   */

  /**
   * The block filling the soil layer between bedrock and the surface.
   *
   * [blighted] has **no default**, deliberately. This file's whole argument is that a default here is an
   * answer given on behalf of a case nobody has thought about, and `false` would be exactly that for the
   * next caller who forgets corrupted ground exists.
   */
  fun soil(biome: Biome, blighted: Boolean): BlockType = blight(
    when (biome) {
    // Both wetlands sit on saturated ground, and so does a river bank: peat, silt and floodplain mud are one
    // material here. They used to be two - see [cap], where the two wetlands used to part and no longer do.
    Biome.BOG, Biome.SWAMP, Biome.RIPARIAN -> BlockType.MUD
    Biome.BEACH, Biome.DESERT -> BlockType.SAND

    // Ash and lapilli over cooling rock. `BiomeStage.soilDepthAt` returns zero for a volcanic field, so this is
    // reached only where a caller asks about one directly - but answering `DIRT` there would be a claim that a
    // flow field has topsoil, and this file's whole argument is that a plausible wrong answer is the dangerous
    // kind. GRAVEL is the closest thing in the palette to unwelded tephra, and it needs no new block.
    Biome.VOLCANIC_FIELD -> BlockType.GRAVEL

    // Everything else - a geothermal basin as much as a tundra. There was a colder DIRT here once,
    // PERMAFROST, distinguished from this by nothing but a temperature threshold and its own colour on the
    // client; the palette pass folded it back into DIRT and freed its id (35) rather than keep a material
    // with no material difference.
    else -> BlockType.DIRT
    },
    blighted
  )

  /**
   * What steep ground shows instead of soil, or null for "whatever bed is exposed there".
   *
   * Null is the interesting half, and it is why this replaced a single `GRAVEL`. A rock cliff should show the
   * rock, and [Stratigraphy] already knows which bed the surface cuts - so a limestone crag comes out white
   * against grey stone and granite below it, for free and with no table to keep consistent. What is left here
   * are the biomes whose steep ground is made of something that is *not* the bedrock under it.
   *
   * This is the half of the old `CLIFF` biome worth keeping. That biome capped every steep cell in the world
   * in one grey gravel, so an ice cliff, a dune scarp and a granite crag were indistinguishable - and it had
   * to erase the biome to say so, which is what made it unable to tell them apart in the first place.
   *
   * Exhaustive with no `else`, for the reason at the top of this object.
   */
  fun bareCover(biome: Biome): BlockType? = when (biome) {
    // An ice cliff is ice. The client tells it from a flat sheet by the mesh normal, not by the material.
    Biome.ICE_SHEET -> BlockType.ICE
    // A dune scarp, and a sea cliff on a sand coast.
    Biome.DESERT, Biome.BEACH -> BlockType.SAND
    // Soft rock *is* the definition of badlands, so the bed and the bare cover agree here anyway - and since
    // the four sedimentary rocks became one, they agree literally: this names the same block the bed under it
    // is made of. Kept as an explicit arm rather than dropped to `null` because that agreement is a fact
    // about badlands, not a coincidence to rely on from a distance.
    Biome.BADLANDS -> BlockType.STONE

    // A crater wall is basalt whatever the bed under the volcano happens to be, because the volcano built it.
    // This is the one entry where naming a material beats showing the exposed bed: [Stratigraphy] knows the
    // regional stratigraphy and knows nothing about a cone stamped on top of it.
    Biome.VOLCANIC_FIELD -> BlockType.BASALT

    // Travertine, which *is* limestone - so a hot-spring terrace comes out white, and the sinter aprons around
    // a geyser read as the same material as the karst country a cave system would be in.
    Biome.GEOTHERMAL_BASIN -> BlockType.LIMESTONE

    Biome.OCEAN, Biome.LAKE, Biome.TUNDRA, Biome.TAIGA, Biome.COLD_DESERT, Biome.ALPINE,
    Biome.TEMPERATE_FOREST, Biome.TEMPERATE_RAINFOREST, Biome.GRASSLAND, Biome.DRYLAND,
    Biome.TROPICAL_SEASONAL_FOREST, Biome.TROPICAL_RAINFOREST,
    Biome.BOG, Biome.SWAMP, Biome.RIPARIAN -> null
  }

  /**
   * The single topmost block of a column.
   *
   * @param waterDepth metres of water above the column, or 0 when it is dry land
   * @param blighted whether this column stands on corrupted ground; see [soil] for why it has no default
   */
  fun cap(biome: Biome, temperature: Double, waterDepth: Double, blighted: Boolean): BlockType {
    // Under water before anything else, and not blighted: corruption is zero over lakes and sea by
    // construction, so a blighted lake bed could only ever be a caller passing the wrong flag.
    if (waterDepth > DEEP_WATER) return BlockType.MUD
    if (waterDepth > 0.0) return shoreMaterial(temperature)

    // Materials that outrank a snow cap. Ice already is frozen water, and the three bare-ground biomes are
    // bare because nothing settles on them - which is as true in a blizzard as it is in a drought.
    val bare = when (biome) {
      Biome.ICE_SHEET -> BlockType.ICE
      Biome.BADLANDS -> BlockType.STONE
      Biome.BEACH, Biome.DESERT -> BlockType.SAND

      /*
       * And this is what melts a volcano's summit ice, with no temperature term in the chunk tier at all.
       *
       * Both volcanic biomes are in the pass that **outranks the snow line**, so `SurfaceCover.cap` never
       * reaches its `temperature < SNOW_TEMPERATURE` branch on volcanic ground - a hotspot cone at 3,800 m is
       * far below freezing by lapse rate and would otherwise be capped in snow like any other summit. That is
       * the whole reason `LocalTemperature`'s geothermal term is deliberately *not* mirrored here: the effect
       * that mattered is expressible as a biome, and a biome costs the chunk cache nothing extra.
       *
       * Basalt rather than the tephra `soil` names, because a cap is the single topmost block and what you see
       * standing on a young flow is the flow.
       */
      Biome.VOLCANIC_FIELD -> BlockType.BASALT
      Biome.GEOTHERMAL_BASIN -> BlockType.LIMESTONE

      Biome.OCEAN, Biome.LAKE, Biome.TUNDRA, Biome.TAIGA, Biome.COLD_DESERT, Biome.ALPINE,
      Biome.TEMPERATE_FOREST, Biome.TEMPERATE_RAINFOREST, Biome.GRASSLAND, Biome.DRYLAND,
      Biome.TROPICAL_SEASONAL_FOREST, Biome.TROPICAL_RAINFOREST,
      Biome.BOG, Biome.SWAMP, Biome.RIPARIAN -> null
    }
    if (bare != null) return blight(bare, blighted)

    if (temperature < SNOW_TEMPERATURE) return BlockType.SNOW

    return blight(
      when (biome) {
      // Both wetlands, in one material, and the merge is a **deliberate loss of a distinction** rather than a
      // simplification that cost nothing. These were peat and clay: brown fibrous peat under open sky for a
      // bog, dark silt under a closed canopy for a swamp, and the pair was the whole of what made the two
      // read as different ground from above. What is left to tell them apart is the canopy - which is the
      // thing a player is actually looking at, and the reason the two-material version was worth giving up.
      // If they ever need to differ again, differ them by texture on one material before adding a second.
      Biome.BOG, Biome.SWAMP -> BlockType.MUD
      Biome.TUNDRA, Biome.COLD_DESERT -> BlockType.DIRT
      Biome.ALPINE -> BlockType.GRAVEL
      // The other half of keeping grassland out of the dry-grass merge. Both are open country under grass and
      // both used to cap in GRASS, so a third of the world's land came out one green; see [BlockType.DRY_GRASS].
      Biome.DRYLAND -> BlockType.DRY_GRASS

      Biome.OCEAN, Biome.LAKE, Biome.TAIGA,
      Biome.TEMPERATE_FOREST, Biome.TEMPERATE_RAINFOREST, Biome.GRASSLAND,
      Biome.TROPICAL_SEASONAL_FOREST, Biome.TROPICAL_RAINFOREST, Biome.RIPARIAN,
      // Unreachable: the pass above returned for each of these. Listed so that the two `when`s stay
      // exhaustive over the same enum and a new biome is a compile error in both.
        Biome.ICE_SHEET, Biome.BADLANDS, Biome.BEACH, Biome.DESERT,
        Biome.VOLCANIC_FIELD, Biome.GEOTHERMAL_BASIN ->
          BlockType.GRASS
      },
      blighted
    )
  }

  /**
   * What a river lays on its own bed, from unit stream power in W/m2.
   *
   * **This exists because the bed was running the sea's rule.** [cap] answers any submerged column
   * shallower than [DEEP_WATER] with [shoreMaterial] - which is right for a shallow marine shelf and
   * wrong for a channel a metre and a half deep, and it put a bright sand beach down the middle of every
   * river in the world. Depth cannot tell the two apart: a river is *always* shallow by that rule.
   *
   * Stream power can, and it is the quantity that physically decides the answer. `omega = gamma Q S / w`
   * is the rate the flow does work on its own bed per unit area: above a few hundred W/m2 it strips
   * everything loose and runs on rock, in the tens it holds a gravel or cobble bed, below that it can
   * carry sand but not gravel, and in a sluggish lowland reach it drops silt. That is the real
   * downstream sequence, and it comes out of the reach's own slope and discharge rather than a table.
   *
   * No new [BlockType]: every material here already exists, so the block palette - and with it
   * `blockPaletteVersion` - does not move for this.
   */
  fun riverBed(unitStreamPower: Double, temperature: Double): BlockType = when {
    unitStreamPower >= BEDROCK_POWER -> BlockType.STONE
    unitStreamPower >= GRAVEL_POWER -> BlockType.GRAVEL
    // Sand, or shingle where it is too cold to weather to sand - the same call the shore makes, because
    // a cold river sorts its bed by the same physics a cold beach does.
    unitStreamPower >= SAND_POWER -> shoreMaterial(temperature)
    else -> BlockType.MUD
  }

  /**
   * The blighted twin of a cover material, or the material itself.
   *
   * **Wrapped around the two tables rather than branched inside them**, and that is the point: corruption is
   * orthogonal to biome, so a `blighted ->` arm inside either `when (biome)` would dilute the exhaustiveness
   * this file exists to defend - the next biome added would compile against the corrupted branch and not the
   * clean one, or the reverse.
   *
   * The `else` here is a real default, not a swept-under-the-rug case: this is a mapping over a
   * sixty-material palette that answers for five of them and leaves the rest alone **by construction**, not a
   * dispatch with a hole in it. Snow, ice, gravel, masonry and every rock reach it and are meant to.
   */
  fun blight(block: BlockType, blighted: Boolean): BlockType =
    if (!blighted) block else when (block) {
      // Dry grass shares grassland's blighted twin rather than getting one of its own: corrupted ground is
      // corrupted ground, and a fifth palette row to distinguish two shades of dead scrub buys nothing.
      BlockType.GRASS, BlockType.DRY_GRASS -> BlockType.BLIGHTED_GRASS
      // Mud shares dirt's twin for dry grass's reason, and with less to lose: corrupted ground is corrupted
      // ground, and a corrupted bog was never going to be told from corrupted earth by its colour.
      BlockType.DIRT, BlockType.MUD -> BlockType.BLIGHTED_DIRT
      BlockType.SAND -> BlockType.BLIGHTED_SAND
      else -> block
    }

  /**
   * What a coastline segment puts on a column, or null where the column is outside its strand.
   *
   * The counterpart of [SurfaceSampler.shoreCoverAt] and the reason that one stays: this answers where a traced
   * coastline claims the column and knows the shore's *kind*, and that one answers everywhere else - a lake
   * edge, a river bank, and any coast the trace did not reach. The two agree about the materials because both
   * end at [shoreMaterial].
   *
   * A cliff and a rocky shore return null rather than a block: their strand is nothing, and null is what lets
   * the materialiser's own bare-rock rule show the bed that is actually exposed there - a granite headland in
   * granite and a limestone one white, from the stratigraphy and with no table to keep consistent.
   *
   * Exhaustive with no `else`, for the reason at the top of this object.
   */
  fun shoreCover(
    shore: CoastShoreSampler.Shore,
    heightAboveWater: Double,
    temperature: Double
  ): BlockType? {
    // Outside the strand, or above the berm the waves built. Both bounds, because a wide strand on ground that
    // climbs steeply would otherwise run up the hillside behind it.
    if (shore.distance > shore.beachWidth) return null
    if (heightAboveWater > shore.bermHeight) return null

    return when (shore.kind) {
      ShoreKind.SAND_BEACH -> shoreMaterial(temperature)
      ShoreKind.SHINGLE_BEACH -> BlockType.GRAVEL
      ShoreKind.DELTA_FLAT, ShoreKind.SALT_MARSH -> BlockType.MUD
      ShoreKind.ROCKY_SHORE, ShoreKind.SEA_CLIFF -> null
    }
  }

  /**
   * What a shore is made of at this temperature: sand, or shingle where it is too cold to weather to sand.
   *
   * Named rather than inlined into [cap] because the dry strand above the waterline has to be made of the same
   * thing as the bed below it, and the two are decided in different files. Copying the branch would let a cold
   * coast come out shingle under the water and sand above it, which is a seam drawn in exactly the place this
   * whole change exists to remove.
   */
  fun shoreMaterial(temperature: Double): BlockType =
    if (temperature < COLD_SHORE_TEMPERATURE) BlockType.GRAVEL else BlockType.SAND

  /** Mean annual temperature below which a shore weathers to shingle rather than to sand. */
  const val COLD_SHORE_TEMPERATURE = 2.0

  /** Mean annual temperature below which the surface holds permanent snow. */
  const val SNOW_TEMPERATURE = -1.5

  /** Water depth beyond which the bed is fine mud rather than sand. */
  const val DEEP_WATER = 60.0

  /**
   * Unit stream power in W/m2 at which a channel runs on bare rock.
   *
   * The three thresholds below are the literature's rough bands for bedrock-channel onset and the
   * gravel/sand transition, and they are **starting values that have to be earned**. Worked against the
   * channels this pipeline actually produces: a steep mountain creek (Q 0.3, S 0.08, w 3) gives 78 and
   * comes out gravel; a mid reach (Q 2, S 0.01, w 6) gives 327 and comes out gravel; a lowland trunk
   * (Q 5, S 0.0008, w 9) gives 4.4 and comes out silt.
   *
   * A classifier with a dead arm - a rock band no world ever reaches, or a silt band that swallows
   * everything - is a subsystem that ships complete, tested and never reached, which is this module's
   * most-repeated failure. `RiverBedTest` histograms all four over a real world and requires each to
   * hold a share of the stations rather than trusting these numbers.
   */
  const val BEDROCK_POWER = 1_200.0

  /** Unit stream power in W/m2 above which the flow can move gravel. See [BEDROCK_POWER]. */
  const val GRAVEL_POWER = 45.0

  /** Unit stream power in W/m2 above which the flow can carry sand but not gravel. See [BEDROCK_POWER]. */
  const val SAND_POWER = 8.0
}
