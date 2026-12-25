package net.bestia.worldgen.hydro

import net.bestia.worldgen.climate.ClimateStage
import net.bestia.worldgen.core.BaseHeightField
import net.bestia.worldgen.core.CellRegion
import net.bestia.worldgen.core.FeatureIds
import net.bestia.worldgen.core.GenContext
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.Params
import net.bestia.worldgen.core.Parallel
import net.bestia.worldgen.core.ParamsDigest
import net.bestia.worldgen.core.Resolution
import net.bestia.worldgen.core.Stage
import net.bestia.worldgen.core.StageId
import net.bestia.worldgen.core.StageOutput
import net.bestia.worldgen.core.StageResult
import net.bestia.worldgen.core.StageScale
import net.bestia.worldgen.core.Timings
import net.bestia.worldgen.fields.Grid
import net.bestia.worldgen.fields.IntGrid
import net.bestia.worldgen.fields.Noise
import net.bestia.worldgen.fields.Tables
import net.bestia.worldgen.geo.DetailParams
import net.bestia.worldgen.geo.ErosionStage
import net.bestia.worldgen.geo.GlacialStage
import net.bestia.worldgen.geo.TectonicsStage
import net.bestia.worldgen.geo.WorldHeightField
import net.bestia.worldgen.vector.FeatureEvaluator
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.LinearFeatures
import net.bestia.worldgen.vector.PointFeature
import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Profiles
import net.bestia.worldgen.vector.RadialProfiles
import net.bestia.worldgen.vector.TiledFeatureEvaluator
import net.bestia.worldgen.vector.Vec2d
import net.bestia.worldgen.vector.VectorFeature
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Tuning for [HydrologyStage]. */
data class HydrologyParams(

  /** Fraction of precipitation that becomes runoff rather than evaporating or recharging aquifers. */
  val runoffCoefficient: Double = 0.34,

  /**
   * Catchment area in square metres at which a cell starts carrying a channel, at mean rainfall.
   *
   * A *catchment area* rather than a discharge, and that is the fix for small worlds rather than a refactor of
   * one. Channel initiation is scale-free in nature - drainage density is roughly constant, and real channels
   * begin after well under a square kilometre - so expressing the threshold as an area makes it mean the same
   * thing on a world of any size. The equivalent discharge is derived from this and the world's own mean
   * rainfall, which is what keeps the arid-versus-humid distinction that [aridityExponent] exists for.
   *
   * Written as an absolute discharge, as it was, the threshold quietly encoded "and the world is four thousand
   * kilometres across": a 128 km world has catchments a fiftieth of the size, so nothing reached it and the
   * world came out with two rivers. Scaled by [WorldConfig.scaleByArea], so a small world's detail scale brings
   * it down further still.
   *
   * Set for a trunk to gather many brooks: six 128 km worlds average 236 confluences each at this value.
   *
   * It is *only* the count. Where a river starts is [channelSlopeExponent]'s question and how far it runs is
   * [aridityExponent]'s. The threshold is a *discharge* derived from this area and the world's mean rainfall, so
   * it has to be re-measured when the climate model changes how rainfall is distributed.
   */
  val channelCatchmentArea: Double = 30_000_000.0,

  /**
   * How strongly the channel threshold rises in dry regions.
   *
   * Scaling the threshold by local rainfall rather than using one figure everywhere is what gives an
   * arid region sparse drainage. With a fixed threshold a desert gets the same dense dendritic network
   * as a rainforest, only with less water in it, and the map stops distinguishing them.
   *
   * This is the knob for **how long** a river is, which is not obvious and is why it was the one to move. It is
   * an exponent on a ratio, so at 1.0 an interior receiving a third of the mean rainfall needs three times the
   * catchment before it carries a channel - and on a continental world, where the interior *is* dry, that
   * pushes every channel head down towards the coast and leaves the uplands with no drainage drawn at all.
   * At 0.55 a dry interior still gets a sparser network than a wet coast, which is the whole point of the
   * term, but a river that rises in the mountains is still drawn as rising in the mountains.
   */
  val aridityExponent: Double = 0.55,

  /**
   * How strongly the channel threshold falls on steep ground. Zero restores the area-only threshold.
   *
   * This is the slope-area law for channel initiation - Montgomery and Dietrich's `A * S^n > constant` - and
   * without it the threshold is an area alone, which is wrong in the one way that shows. A hillside sheds its
   * water into a defined channel after a few hectares; a floodplain of the same catchment carries no channel
   * at all, because there is no gradient to cut one. Ignoring that put every channel head on the coastal plain
   * - the only place a purely area-based threshold is ever reached first - and the map came out as combs of
   * short parallel streams running straight off the shore, with the uplands they should have risen in blank.
   *
   * The ratio it is applied to is against **this world's own mean land slope**, not against a constant, for the
   * same reason [channelCatchmentArea] is converted using this world's own mean rainfall: it makes the term a
   * redistribution rather than a discount. A fixed reference slope has to be either above or below a given
   * world's typical ground, and whichever it is, it moves every threshold on the map in that direction and
   * silently becomes a second control on how many rivers there are. Measured: a reference of 0.03 on a world
   * whose land averages nearly three times that took the river count from 93 to 270 while barely moving where
   * the heads sat, which is the wrong axis entirely.
   *
   * The literature puts the exponent near 2 for debris-flow-dominated heads. That is measured at metres, not at
   * kilometre cells where a slope is already an average over a thousand metres of ground, so the spread here
   * would be enormous - hence 1.0 and a hard clamp rather than the textbook figure.
   */
  val channelSlopeExponent: Double = 1.0,

  /**
   * Largest factor the slope term may move the threshold, either way.
   *
   * A clamp rather than a taper because the tails are where this misbehaves: a flat lake bed approaches zero
   * slope and would demand an infinite catchment, and a cliff face would carry a channel from its first cell.
   */
  val channelSlopeRange: Double = 2.0,

  /**
   * Metres of channel that must lie upstream of a cell before it is drawn at all, before world scaling.
   *
   * **The anti-comb knob.** See [RiverNetwork.trimHeadwaters] for the mechanism and the measurement. In
   * short: the herringbone is not a routing artefact and cannot be removed by perturbing the routing or by
   * raising the discharge threshold - it is genuine drainage on genuine ground, drawn at a scale that should
   * not be showing it, and the fix is to stop drawing the fingertips.
   *
   * This is the knob for **how fine** the drawn network is, which is a third axis alongside
   * [channelCatchmentArea]'s how-many and [aridityExponent]'s how-long. Raising it shortens every river a
   * little and deletes the short ones entirely; it never thins a trunk, because a trunk has kilometres of
   * channel above it before the trim reaches anything that matters.
   */
  val minHeadwaterLength: Double = 3_500.0,

  /**
   * Routing cells per world cell edge when the river network is traced.
   *
   * The world raster is a kilometre a cell, and steepest descent on it gives a river the shortest path over the
   * grid. Traced on a finer grid over the ground a chunk builds, the bends come from the land.
   */
  val routingRefinement: Int = 4,

  /** Randomness in which way a cell of the finer grid drains. See [FlowRouting.solve]. */
  val routingWander: Double = 0.75,

  /** Most cells that finer grid may have; a larger world is refined less. */
  val maxRoutingCells: Int = 4_194_304,

  /** Narrowest a river may be where it reaches the sea, before its estuary. Smaller systems are not drawn. */
  val minSeaMouthWidth: Double = 8.0,

  /**
   * How far a small world's channels are widened: the hydraulic width times `detailScale` to this power.
   *
   * A 128 km world has a sixteenth of the reference catchment and so a quarter of the width. Zero leaves it so.
   */
  val widthScaleExponent: Double = 0.35,

  /** Metres of water evaporated from a lake surface per year. Decides which basins are salt lakes. */
  val evaporationDepth: Double = 1.1,

  /** Hydraulic geometry: `width = a * Q^0.5`. */
  val widthCoefficient: Double = 4.2,

  /** Hydraulic geometry: `depth = b * Q^0.4`. */
  val depthCoefficient: Double = 0.36,

  /** Floodplain half-width coefficient: `shoulder = c * Q^0.35`. */
  val shoulderCoefficient: Double = 24.0,

  /**
   * Narrowest and shallowest channel worth cutting, in voxels. See [ChannelGauge] for why these exist.
   *
   * In voxels rather than metres because what they defend against is the grid's resolution, not anything about
   * water: the hydraulic geometry above is correct and still produces channels this pipeline cannot draw.
   */
  val minChannelWidthVoxels: Double = 3.0,
  val minChannelDepthVoxels: Double = 2.0,

  /**
   * Station and vertex spacing along a river centerline, in metres.
   *
   * Sets the finest meander the geometry can hold: `Polyline.offsetLaterally` moves vertices, so a wave needs
   * [MIN_WAVELENGTH_STATIONS] of them to come out as a curve.
   */
  val stationSpacing: Double = 30.0,

  /**
   * Meander amplitude as a fraction of the meander wavelength, before slope confinement.
   *
   * A fraction of the wavelength rather than a multiple of the channel width, and that swap is the whole
   * of the fix for rivers that came out straight. Sinuosity is dimensionless, so the knob that sets it
   * has to be too - and width is the one quantity that cannot set it here, because [ChannelGauge]'s
   * floor pins most of the network to exactly three voxels wide. Amplitude tied to width therefore gave
   * every river in the world the same gentle wiggle whatever its size.
   *
   * **Above one, and that is not a geometry error.** For `y = A sin(2 pi x / L)` sinuosity is about
   * `1 + (pi A / L)^2`, so a ratio near 0.3 ought to give 1.5 and this ought to be a number well under
   * one. It is not, because [Meander.offset] blends two octaves of *gradient* noise and gradient noise
   * spends almost none of its time near its own bound: measured on the reference world, the realised
   * swing is about **0.17** of the stated amplitude, not the half a first estimate assumed. So this is a
   * scale factor on a noise field rather than a literal amplitude-to-wavelength ratio, and the only honest
   * way to set it is to move it and read `ProbeMain --channels` back.
   *
   * The measurements it was set from, on the genesis world at 1 km cells:
   *
   * | ratio | median sinuosity | reaches under 1.05 |
   * |---|---|---|
   * | 0.30 | 1.023 | 62.5% |
   * | 0.65 | 1.056 | 43.9% |
   * | 1.10 | 1.093 | 29.3% |
   *
   * A real lowland river runs 1.2 to 1.5 and this is still under that, deliberately: the reaches here are
   * kilometres long and a player sees a hundred metres of one, where a median of 1.09 is already some
   * forty metres of lateral swing over a six-hundred-metre bend. Pushing to a textbook figure would be
   * tuning a statistic rather than a view.
   *
   * ### What actually bounds it, and what does not
   *
   * There is **no amplitude-to-wavelength bound**, and it is worth writing that down because it is an
   * easy and plausible mistake: `y = A sin(2 pi x / L)` is a simple curve for every `A`, and offsetting a
   * *straight* line by it can never make the result cross itself however large `A` grows. A first pass at
   * this file asserted `A <= 0.21 L` on a parallel-curve cusp argument and was wrong twice over - the
   * argument is about offsetting a curve by a *constant*, which is not what happens here, and the bound
   * it produced rejected this field's own default, so `WorldParams.DEFAULT` did not survive its own
   * `require`.
   *
   * What does bound it is the **base line's own curvature**. `Polyline.offsetLaterally` displaces each
   * vertex along the local normal of the line it is given, so pushing inward past that line's centre of
   * curvature folds the result. The limit is therefore `amplitude < radius of curvature of the smoothed
   * D8 path`, which is a property of that path rather than a ratio of the meander, and cannot be checked
   * from this value alone. The smoothed path carries radii in the hundreds of metres at 1 km cells;
   * [meanderAmplitudeCap] and the slope confinement are what hold the amplitude under them.
   *
   * A fold is not a crash if one ever happens: `Polyline.project` is a nearest-segment search and stays a
   * pure function of position, so the seam guarantee holds. It would show as a step in the bed and the
   * water surface where the station parameter jumps across the crossing.
   */
  val meanderAmplitudeRatio: Double = 1.80,

  /**
   * How strongly longitudinal slope suppresses wandering. At a slope of `1/this` the amplitude is halved.
   *
   * Promoted out of a private constant in [Meander], where it reached no `ParamsDigest` at all and could
   * therefore be retuned without moving a single version number.
   *
   * At 30, a bed falling 8.5 m/km keeps four fifths of its swing and a headwater at 0.05 keeps two fifths.
   */
  val meanderConfinement: Double = 30.0,

  /**
   * Bend tightness - `curvature * width` - at which half of [thalwegOffset] is reached.
   *
   * Promoted out of [Profiles.ChannelShape]'s own default for [meanderConfinement]'s reason: the
   * construction site let it default, so it reached no digest.
   *
   * **Deliberately not the 0.3 that `ChannelShape`'s KDoc suggests.** That advice assumed tightening the
   * meanders would lift bend tightness into the 0.3-0.5 band a real meander apex sits in. It does not,
   * because tightness is `curvature * width` and the *width* is unchanged: peak curvature of an
   * amplitude-`A`, wavelength-`L` sinusoid is `A (2 pi / L)^2`, which takes the reference 14 m channel
   * from 0.085 to about 0.10-0.12 - not to 0.3. Setting 0.3 here would put every bend in the world back
   * down in the flat foot of the response and *weaken* the thalweg offset, which is the opposite of what
   * that paragraph was reaching for.
   */
  val meanderBendScale: Double = 0.12,

  /** Ceiling on meander amplitude in metres, so a trunk river cannot wander off its own floodplain. */
  val meanderAmplitudeCap: Double = 700.0,

  /**
   * Meander wavelength as a multiple of the channel width. Rivers measure 10 to 14.
   *
   * The narrowest channels take the floor of [MIN_WAVELENGTH_STATIONS] stations instead.
   */
  val meanderWidthFactor: Double = 14.0,

  /**
   * How far the deepest line of the channel sits off centre on a full bend, as a fraction of the half-width.
   *
   * The cure for the extruded look. Written on `abs(lateral)`, as it was, every cross-section of every river
   * in the world is exactly symmetric for its whole length - which no channel cut by water has ever been.
   * See [Profiles.ChannelShape] for how the parabola is stretched rather than translated, and why the point
   * bar that falls out of it can stand above the water as a gravel bank.
   *
   * Zero restores the symmetric parabola exactly, including skipping the curvature station channel.
   */
  val thalwegOffset: Double = 0.45,

  /**
   * How far the bank and bed wander in and out, as a fraction of the channel's own width.
   *
   * A fraction rather than metres because the floor in [ChannelGauge] means the narrowest channels are 3 m
   * wide: half a metre of wobble is a third of the half-width there and a rounding error on a trunk, so an
   * absolute figure cannot be right for both. Zero disables the noise.
   */
  val bankRoughness: Double = 0.12,

  /**
   * Wavelength of that wander, as a multiple of channel width.
   *
   * Below about half a width the wobble stops reading as an irregular bank and starts reading as static;
   * well above one width it reads as the channel changing size rather than as a ragged edge.
   */
  val bankRoughnessWavelength: Double = 0.8,

  /**
   * Reaches shorter than this in metres are dropped: they are single-cell stubs at drainage divides.
   *
   * Applied twice - once to the routed reach and again to what is left of one whose mouth was cut back to
   * the shoreline, which is what takes out the coastal stubs that are almost entirely seaward of it. On the
   * reference world that is six of forty-six.
   */
  val minReachLength: Double = 700.0,

  /** Confluence smoothing disc radius, as a multiple of the joined channel's width. */
  val confluenceRadiusFactor: Double = 1.7,

  /**
   * Least distance outside the wetted edge that the bed must clear, when the corridor is probed.
   *
   * A floor rather than the whole answer, because what it has to clear scales with the channel: the
   * profile's bank wobble is [bankRoughness] of the width, so on a 33 m trunk the real bank moves in and
   * out by four metres where on a 3 m creek it moves by a third of one. See `corridorReach`, which takes
   * the larger of this and the wobble.
   *
   * It was a flat four metres at first, which held on every 128 km world and failed on a 600 km one - the
   * widest channels there run past 30 m and the wobble past four, so the bed was measured over ground that
   * stopped short of its own bank. The bank invariant found it; no unit test could have.
   */
  val bankContainment: Double = 4.0,

  /**
   * Metres the bank top is set below the lowest ground sampled across the corridor.
   *
   * Covers the ground *between* the [bedProbeSamples] lateral probes: they span some twenty metres
   * against a detail wavelength of 340 m, so ground between two of them cannot be far below either. A
   * third of a voxel is also under the rounding the fill rule already applies.
   */
  val bedFreeboard: Double = 0.35,

  /**
   * Share of the floodplain half-width the bed is graded to. See `corridorReach`.
   *
   * Under one because the shoulder eases back to the terrain over its whole width, so its outer reaches
   * are the surrounding land rather than the valley floor, and grading to those would cut a trench. Well
   * over a half so the probe reaches past whatever the channel itself is standing on.
   */
  val floodplainShare: Double = 0.65,

  /** Least lateral samples per station when probing the corridor. Odd, so one lands on the centreline. */
  val bedProbeSamples: Int = 5,

  /**
   * Widest gap allowed between two lateral corridor samples, in metres.
   *
   * What actually decides the sample count on anything but the narrowest channel. Four metres is under the
   * shortest wavelength `WorldHeightField` can produce, so nothing the detail noise does can hide between
   * two samples; what used to hide there was the edge of a valley.
   */
  val bedProbeGap: Double = 4.0,

  /**
   * Fraction of the channel depth left between the water surface and the bank top.
   *
   * Moved here out of a private constant in `RiverWaterSampler`, because the water surface is now a
   * station channel this stage decides rather than something the chunk tier re-derives. A channel runs
   * nearly full rather than brim full: a river level with its banks is a river in flood, and every river
   * in the world being in flood reads as a mistake.
   */
  val channelFreeboard: Double = 0.25,

  /**
   * Share by which the channel opens out **above** its mean width, along its own length.
   *
   * The pool-and-riffle term, and the answer to a width that is a pure function of discharge: discharge
   * only changes at a confluence, so a reach between two junctions came out the same width to the metre
   * for its whole length.
   *
   * **One-sided, upward only, and that is the whole reason it is safe.** Multiplying symmetrically would
   * take a floored 3 m channel down to 2 m - under the three voxels of wetted width
   * [minChannelWidthVoxels] exists to guarantee - and would reintroduce exactly the dashed-line-of-water
   * flicker [ChannelGauge] documents at length. Upward only: 3 m becomes 3.0-4.65 m, 9 m becomes 9-14 m.
   *
   * This is *not* the invented size gradient [ChannelGauge]'s KDoc argues against. That argument is about
   * how big a river is, and it is right - depth cannot express it. Pool-riffle structure is a different
   * claim: along-channel rather than between-channel, present in every alluvial river, and saying nothing
   * about the river's size.
   */
  val channelWidthVariation: Double = 0.55,

  /** Wavelength of that opening out, as a multiple of the meander wavelength. One riffle per half bend. */
  val channelWidthWavelength: Double = 0.60,

  /**
   * Extra depth in the pools, as a share of the riffle depth.
   *
   * Driven by the *inverse* of the width term, because a pool is deep and narrow where a riffle is wide
   * and shallow. That is what makes the two read as one structure rather than two unrelated noises. The
   * water surface is unaffected: it is computed from the unvaried gauge depth, so a pool deepens the bed
   * under a level surface instead of dipping the surface itself.
   */
  val poolDepthShare: Double = 0.40,

  /**
   * Metres from a channel head over which a headwater is held at a stream's shape. See [RiverEnds].
   *
   * Over this stretch the pool-riffle opening out ([channelWidthVariation]) is faded in from nothing and the
   * floodplain narrows towards [sourceShoulderShare], so a river visibly begins as a stream in a tight valley.
   * It cannot begin *narrower* than [minChannelWidthVoxels]: below that the water flickers, for the reason
   * [ChannelGauge] gives. Only reaches that start at a channel head taper; one below a confluence keeps the
   * width of the water it was handed.
   */
  val sourceTaperLength: Double = 3_000.0,

  /** Floodplain half-width at a channel head, as a share of what its discharge would give it. */
  val sourceShoulderShare: Double = 0.45,

  /**
   * Range of an estuary's flare: width at the mouth over the width without it. See [RiverEnds.mouthFor].
   *
   * Every sea-ending reach draws its own flare inside this range, skewed by [estuarySkew] towards the bottom,
   * so most mouths open modestly and a few open into a broad funnel. A maximum of one turns estuaries off.
   */
  val estuaryFlareMin: Double = 1.3,
  val estuaryFlareMax: Double = 3.0,

  /** How strongly the flare draw favours the bottom of its range. One is uniform. */
  val estuarySkew: Double = 2.2,

  /** Length of the opening out as a multiple of the flared mouth width, drawn per reach inside this range. */
  val estuaryLengthFactorMin: Double = 15.0,
  val estuaryLengthFactorMax: Double = 45.0,

  /** Bounds on that length in metres, whatever the multiple gives. */
  val estuaryMinLength: Double = 250.0,
  val estuaryMaxLength: Double = 4_000.0,

  /**
   * Fall per metre over a reach's last kilometres at which the ground leans neither way on the flare.
   *
   * Steeper than this leans towards a wide, drowned-valley mouth; flatter leans towards a small flare, because
   * a flat mouth is where a delta forms instead.
   */
  val estuaryReferenceGradient: Double = 0.004,

  /**
   * The chunk tier's detail noise, because this stage now cuts its channels into the surface a chunk
   * will actually build.
   *
   * Held for the reason [PondParams] holds it, and with a sharper edge. The bed used to come from the
   * coarse depression-filled raster while the chunk tier lifts that raster *plus* up to 15-24 m of
   * analytic detail - against a channel 2 m deep. Wherever the detail put the real ground below the
   * coarse bed there was nothing holding the water in, and the river materialised as a slab standing
   * above its own banks. Forwarded by `WorldParams.resolved`, not settable from a params file.
   */
  val detail: DetailParams = DetailParams()
) : Params {
  init {
    require(runoffCoefficient in 0.0..1.0) { "runoffCoefficient must be in [0,1]" }
    require(channelCatchmentArea > 0.0) { "channelCatchmentArea must be positive" }
    require(stationSpacing > 0.0) { "stationSpacing must be positive" }
    require(minChannelWidthVoxels >= 0.0 && minChannelDepthVoxels >= 0.0) {
      "channel gauge floors must not be negative"
    }
    require(aridityExponent.isFinite()) { "aridityExponent must be finite, was $aridityExponent" }
    require(channelSlopeExponent.isFinite()) {
      "channelSlopeExponent must be finite, was $channelSlopeExponent"
    }
    // A factor applied either way, so below 1 it would invert into a *narrowing* of the threshold band and
    // the clamp its KDoc describes would stop being a clamp.
    require(channelSlopeRange >= 1.0) { "channelSlopeRange must be at least 1, was $channelSlopeRange" }
    require(minHeadwaterLength >= 0.0) {
      "minHeadwaterLength must not be negative, was $minHeadwaterLength"
    }
    require(routingRefinement >= 1) { "routingRefinement must be at least 1, was $routingRefinement" }
    require(maxRoutingCells >= 1) { "maxRoutingCells must be at least 1, was $maxRoutingCells" }
    // At one a direction can weigh nothing at all, and a cell with a way down would read as a pit.
    require(routingWander >= 0.0 && routingWander < 1.0) { "routingWander must be in [0,1), was $routingWander" }
    require(minSeaMouthWidth >= 0.0) { "minSeaMouthWidth must not be negative, was $minSeaMouthWidth" }
    require(widthScaleExponent >= 0.0) { "widthScaleExponent must not be negative, was $widthScaleExponent" }
    require(evaporationDepth >= 0.0) { "evaporationDepth must not be negative, was $evaporationDepth" }
    require(widthCoefficient > 0.0) { "widthCoefficient must be positive, was $widthCoefficient" }
    require(depthCoefficient > 0.0) { "depthCoefficient must be positive, was $depthCoefficient" }
    require(shoulderCoefficient >= 0.0) { "shoulderCoefficient must not be negative, was $shoulderCoefficient" }
    require(meanderAmplitudeRatio >= 0.0) {
      "meanderAmplitudeRatio must not be negative, was $meanderAmplitudeRatio"
    }
    require(meanderConfinement >= 0.0) {
      "meanderConfinement must not be negative, was $meanderConfinement"
    }
    require(meanderBendScale > 0.0) { "meanderBendScale must be positive, was $meanderBendScale" }
    require(meanderAmplitudeCap >= 0.0) { "meanderAmplitudeCap must not be negative, was $meanderAmplitudeCap" }
    // A zero wavelength is an infinite-frequency sine along every river in the world.
    require(meanderWidthFactor > 0.0) {
      "meanderWidthFactor must be positive, was $meanderWidthFactor"
    }
    // Above 0.9 the thalweg reaches the bank and the parabola on that side collapses to zero span; the
    // profile clamps anyway, but a value that can only mean "as far as allowed" is better refused here.
    require(thalwegOffset in 0.0..0.9) { "thalwegOffset must be in [0,0.9], was $thalwegOffset" }
    require(bankRoughness >= 0.0) { "bankRoughness must not be negative, was $bankRoughness" }
    require(bankRoughnessWavelength > 0.0) {
      "bankRoughnessWavelength must be positive, was $bankRoughnessWavelength"
    }
    require(minReachLength >= 0.0) { "minReachLength must not be negative, was $minReachLength" }
    require(confluenceRadiusFactor >= 0.0) {
      "confluenceRadiusFactor must not be negative, was $confluenceRadiusFactor"
    }
    require(bankContainment >= 0.0) { "bankContainment must not be negative, was $bankContainment" }
    require(bedFreeboard >= 0.0) { "bedFreeboard must not be negative, was $bedFreeboard" }
    // Odd and at least three: one probe on the centreline and one on each bank is the least that can
    // describe a corridor, and an even count has no centre sample at all.
    require(bedProbeSamples >= 3 && bedProbeSamples % 2 == 1) {
      "bedProbeSamples must be odd and at least three, was $bedProbeSamples"
    }
    require(bedProbeGap > 0.0) { "bedProbeGap must be positive, was $bedProbeGap" }
    require(floodplainShare > 0.0) { "floodplainShare must be positive, was $floodplainShare" }
    require(channelFreeboard in 0.0..1.0) { "channelFreeboard must be in [0,1], was $channelFreeboard" }
    require(channelWidthVariation >= 0.0) {
      "channelWidthVariation must not be negative, was $channelWidthVariation"
    }
    require(channelWidthWavelength > 0.0) {
      "channelWidthWavelength must be positive, was $channelWidthWavelength"
    }
    require(poolDepthShare >= 0.0) { "poolDepthShare must not be negative, was $poolDepthShare" }
    require(sourceTaperLength >= 0.0) { "sourceTaperLength must not be negative, was $sourceTaperLength" }
    require(sourceShoulderShare in 0.0..1.0) {
      "sourceShoulderShare must be in [0,1], was $sourceShoulderShare"
    }
    require(estuaryFlareMin >= 1.0 && estuaryFlareMax >= estuaryFlareMin) {
      "estuary flare range must be 1 <= min <= max, was $estuaryFlareMin..$estuaryFlareMax"
    }
    require(estuarySkew > 0.0) { "estuarySkew must be positive, was $estuarySkew" }
    require(estuaryLengthFactorMin >= 0.0 && estuaryLengthFactorMax >= estuaryLengthFactorMin) {
      "estuary length factor range is inverted: $estuaryLengthFactorMin..$estuaryLengthFactorMax"
    }
    require(estuaryMinLength >= 0.0 && estuaryMaxLength >= estuaryMinLength) {
      "estuary length bounds are inverted: $estuaryMinLength..$estuaryMaxLength"
    }
    require(estuaryReferenceGradient > 0.0) {
      "estuaryReferenceGradient must be positive, was $estuaryReferenceGradient"
    }
  }



  override fun digest() = ParamsDigest()
    .put("runoffCoefficient", runoffCoefficient)
    .put("channelCatchmentArea", channelCatchmentArea)
    .put("aridityExponent", aridityExponent)
    .put("channelSlopeExponent", channelSlopeExponent)
    .put("channelSlopeRange", channelSlopeRange)
    .put("minHeadwaterLength", minHeadwaterLength)
    .put("evaporationDepth", evaporationDepth)
    .put("widthCoefficient", widthCoefficient)
    .put("depthCoefficient", depthCoefficient)
    .put("shoulderCoefficient", shoulderCoefficient)
    .put("minChannelWidthVoxels", minChannelWidthVoxels)
    .put("minChannelDepthVoxels", minChannelDepthVoxels)
    .put("stationSpacing", stationSpacing)
    .put("meanderAmplitudeRatio", meanderAmplitudeRatio)
    .put("meanderConfinement", meanderConfinement)
    .put("meanderBendScale", meanderBendScale)
    .put("meanderAmplitudeCap", meanderAmplitudeCap)
    .put("meanderWidthFactor", meanderWidthFactor)
    .put("routingRefinement", routingRefinement)
    .put("maxRoutingCells", maxRoutingCells)
    .put("routingWander", routingWander)
    .put("minSeaMouthWidth", minSeaMouthWidth)
    .put("widthScaleExponent", widthScaleExponent)
    .put("thalwegOffset", thalwegOffset)
    .put("bankRoughness", bankRoughness)
    .put("bankRoughnessWavelength", bankRoughnessWavelength)
    .put("minReachLength", minReachLength)
    .put("confluenceRadiusFactor", confluenceRadiusFactor)
    .put("bankContainment", bankContainment)
    .put("bedFreeboard", bedFreeboard)
    .put("bedProbeSamples", bedProbeSamples)
    .put("bedProbeGap", bedProbeGap)
    .put("floodplainShare", floodplainShare)
    .put("channelFreeboard", channelFreeboard)
    .put("channelWidthVariation", channelWidthVariation)
    .put("channelWidthWavelength", channelWidthWavelength)
    .put("poolDepthShare", poolDepthShare)
    .put("sourceTaperLength", sourceTaperLength)
    .put("sourceShoulderShare", sourceShoulderShare)
    .put("estuaryFlareMin", estuaryFlareMin)
    .put("estuaryFlareMax", estuaryFlareMax)
    .put("estuarySkew", estuarySkew)
    .put("estuaryLengthFactorMin", estuaryLengthFactorMin)
    .put("estuaryLengthFactorMax", estuaryLengthFactorMax)
    .put("estuaryMinLength", estuaryMinLength)
    .put("estuaryMaxLength", estuaryMaxLength)
    .put("estuaryReferenceGradient", estuaryReferenceGradient)
    .nested("detail", detail.digest().value)
}

/**
 * Stage 4: hydrology. Depression filling, flow routing, lakes, and the river network as vector features.
 *
 * Runs on the eroded surface, so the rivers are in the valleys erosion cut rather than in the valleys
 * the pre-erosion tectonic surface happened to have. Erosion solved its own drainage network on the way
 * there; this solves it once more on the final surface, and that solution is the authoritative one.
 *
 * The output that matters most is not a raster. It is a set of [FeatureKind.RIVER_CHANNEL] features:
 * continuous, resolution-independent centerlines with per-station width, depth and bed elevation, which
 * a chunk two hundred kilometres away can sample and get a channel that lines up with its neighbour's
 * to the millimetre.
 */
class HydrologyStage(
  override val resolution: Resolution = Resolution.KILOMETRE,
  private val params: HydrologyParams = HydrologyParams()
) : Stage {

  override val id = ID

  /**
   * 2: the bed is cut into the detailed chunk-tier surface rather than into the kilometre raster, the
   * water surface became a station channel of its own, and the meander is anchored to the floodplain
   * instead of to the channel width. All three change what this stage *computes*, not merely what it is
   * tuned to - which is what this number is for, and why retuning alone must never move it.
   *
   * 3: a sea mouth is cut where the chunk-tier ground meets the sea, not the kilometre surface, and a reach
   * still on dry ground there walks on downhill to the water. See `shoreCrossing`.
   */
  override val version = 3

  override val paramsVersion get() = params.digest().value

  /**
   * Note **glacial**, which is what makes a post-glacial river run down the trough it should have inherited.
   *
   * Before it, glacial and hydrology were siblings that neither ordered nor could see one another - they ran
   * in the right order only because the topological sort breaks ties on stage name and `"glacial"` sorts
   * first, which is an alphabetical accident standing where a dependency belongs. Declaring it turns that
   * accident into a guarantee, and lets this stage read the surface ice actually left.
   *
   * It also feeds every stage below: dependency scoping is transitive, so habitability, settlement placement
   * and town layout all reach glacial through this one edge and stop deciding things on ground that is not
   * there.
   */
  override val dependencies =
    listOf(TectonicsStage.ID, ClimateStage.ID, ErosionStage.ID, GlacialStage.ID)
  override val scale = StageScale.WORLD

  override val outputs = listOf(
    StageOutput.Raster(LayerId.FLOW_DIRECTION),
    StageOutput.Raster(LayerId.FLOW_ACCUMULATION),
    StageOutput.Raster(LayerId.DISCHARGE),
    StageOutput.Raster(LayerId.WATER_LEVEL),
    StageOutput.Raster(LayerId.LAKE_ID),
    StageOutput.Vector(FeatureKind.RIVER_CHANNEL),
    StageOutput.Vector(FeatureKind.RIVER_CONFLUENCE)
  )

  override fun generate(ctx: GenContext, region: CellRegion): StageResult {
    val metres = region.resolution.metresPerCell
    val cellArea = metres * metres
    val seaLevel = ctx.config.seaLevel

    val surface = ctx.layers.float(LayerId.ELEVATION)
    val elevation = Grid.from(surface)
    val precipitation = Grid.resampled(ctx.layers.float(LayerId.PRECIPITATION), region)

    val network = FlowRouting.solve(elevation, seaLevel, metres)

    val drainageArea = network.accumulate { cellArea }
    val discharge = network.accumulate { runoffAt(precipitation.data[it], cellArea) }

    val lakes = Lakes.identify(
      network = network,
      elevation = elevation,
      discharge = discharge,
      seaLevel = seaLevel,
      evaporationDepth = params.evaporationDepth
    )

    val meanPrecipitation = precipitation.mean().coerceAtLeast(1.0)
    // The discharge that the threshold catchment area yields at this world's mean rainfall. Derived rather than
    // configured, so the same number means the same thing on a world of any size or wetness.
    val channelDischarge = runoffAt(
      meanPrecipitation,
      ctx.config.scaleByArea(params.channelCatchmentArea)
    ).coerceAtLeast(MIN_CHANNEL_DISCHARGE)

    // Both modifiers on the threshold are ratios against this world's own mean, so the base threshold keeps
    // meaning "the catchment a channel needs on ordinary ground under ordinary rain" and each term only says
    // how far from ordinary a cell is. Neither can move the river count on its own; that stays
    // channelCatchmentArea's job.
    val slope = landSlopes(elevation, region, metres, seaLevel)
    val meanSlope = meanOverLand(slope, elevation, seaLevel)
    val slopeFloor = 1.0 / params.channelSlopeRange

    // The surface a chunk will actually build, which is the only surface a channel may be cut into.
    // Built exactly as `PondStage` and `civ/TownStage` build their own, and for the same reason:
    // `assemble` has not run, so `GeneratedWorld.base` does not exist yet. Both layers are in this
    // stage's declared closure already - ELEVATION through glacial, ROCK_HARDNESS through tectonics -
    // so this costs no new dependency edge.
    val ground: BaseHeightField = WorldHeightField(
      elevation = surface,
      hardness = ctx.layers.float(LayerId.ROCK_HARDNESS),
      seed = ctx.config.seed,
      seaLevel = ctx.config.seaLevel,
      params = params.detail
    )

    val gauge = ChannelGauge(params, ctx.config.voxelSize, ctx.config.detailScale.pow(params.widthScaleExponent))
    val refinement = refinementFor(region)
    val fine = region.at(Resolution(metres / refinement))
    val fineMetres = metres / refinement
    val fineGround = Timings.measure("hydro.fineGround") { groundOn(ctx, ground, fine) }
    val fineNetwork = Timings.measure("hydro.fineRoute") {
      FlowRouting.solve(
        fineGround, seaLevel, fineMetres,
        wander = params.routingWander, wanderSeed = GenRng.hash(ctx.seed, id.hash, WANDER_SALT)
      )
    }
    val fineRain = Grid.resampled(ctx.layers.float(LayerId.PRECIPITATION), fine)
    val fineFlow = fineNetwork.accumulate { runoffAt(fineRain.data[it], fineMetres * fineMetres) }

    fun coarseOf(i: Int): Int {
      return (i / fine.width / refinement) * region.width + (i % fine.width) / refinement
    }
    val fineLakes = IntGrid(fine.width, fine.height, IntArray(fineGround.size) { i ->
      val c = coarseOf(i)
      if (lakes.lakeId.data[c] != 0 && fineGround.data[i] <= lakes.surface.data[c]) lakes.lakeId.data[c] else 0
    })

    val graph = RiverNetwork.extract(
      network = fineNetwork,
      discharge = fineFlow,
      lakeId = fineLakes,
      minHeadwaterLength = ctx.config.scaleByLength(params.minHeadwaterLength),
      minSeaDischarge = gauge.dischargeFor(params.minSeaMouthWidth)
    ) { cell ->
      val i = coarseOf(cell)
      // Higher threshold where it is drier, so the network thins out towards the deserts.
      val aridity =
        (meanPrecipitation / precipitation.data[i].coerceAtLeast(1.0)).pow(params.aridityExponent)

      // Lower threshold where it is steep, so channels rise in the mountains rather than on the plain.
      val steepness = (meanSlope / max(slope.data[i], MIN_SLOPE))
        .pow(params.channelSlopeExponent)
        .coerceIn(slopeFloor, params.channelSlopeRange)

      channelDischarge * aridity * steepness
    }

    val features = buildFeatures(ctx, fine, ground, gauge, fineNetwork, fineFlow, graph)

    val direction = IntGrid(region.width, region.height, network.direction.copyOf())

    return StageResult(
      layers = listOf(
        direction.toLayer(LayerId.FLOW_DIRECTION, region),
        drainageArea.toLayer(LayerId.FLOW_ACCUMULATION, region),
        discharge.toLayer(LayerId.DISCHARGE, region),
        lakes.surface.toLayer(LayerId.WATER_LEVEL, region),
        lakes.lakeId.toLayer(LayerId.LAKE_ID, region)
      ),
      features = features
    )
  }

  /** [HydrologyParams.routingRefinement], less where the world is too large for it. */
  private fun refinementFor(region: CellRegion): Int {
    val affordable = sqrt(params.maxRoutingCells.toDouble() / region.cellCount).toInt()
    return min(params.routingRefinement, affordable).coerceAtLeast(1)
  }

  /** The ground a chunk builds, as far as this stage can see it, sampled at the cells of [region]. */
  private fun groundOn(ctx: GenContext, ground: BaseHeightField, region: CellRegion): Grid {
    val metres = region.resolution.metresPerCell
    val out = Grid(region.width, region.height)
    val tilesX = (region.width + GROUND_TILE - 1) / GROUND_TILE
    val tilesY = (region.height + GROUND_TILE - 1) / GROUND_TILE

    Parallel.map(tilesX * tilesY) { tile ->
      val x0 = tile % tilesX * GROUND_TILE
      val y0 = tile / tilesX * GROUND_TILE
      val x1 = min(region.width, x0 + GROUND_TILE)
      val y1 = min(region.height, y0 + GROUND_TILE)
      val carved = FeatureEvaluator(
        ctx.features.query(CellRegion(region.minX + x0, region.minY + y0, x1 - x0, y1 - y0, region.resolution).toWorld())
      )
      for (y in y0 until y1) {
        for (x in x0 until x1) {
          val wx = (region.minX + x + 0.5) * metres
          val wy = (region.minY + y + 0.5) * metres
          out.data[y * region.width + x] = carved.heightAt(wx, wy, ground.heightAt(wx, wy))
        }
      }
    }
    return out
  }

  /**
   * Ground slope everywhere, with everything below sea level flattened to it.
   *
   * [Grid.gradient] is the wrong instrument for channel initiation because at kilometre cells the steepest
   * ground in the world is the shoreline: a cell of coast beside a cell of shelf at -400 m reads as a slope of
   * 0.4, steeper than any mountain front the erosion model produces. Fed that, the slope term does the exact
   * opposite of its purpose - it makes the coast the *easiest* place in the world to start a channel, and the
   * map fills with combs of parallel streams a few cells long hanging off every shore.
   *
   * Clamping the neighbours at sea level asks the question that was meant: how steep is the land here. A
   * channel head is a subaerial feature, and what is under the water offshore has nothing to do with it.
   */
  private fun landSlopes(elevation: Grid, region: CellRegion, metres: Double, seaLevel: Double): Grid {
    fun dry(x: Int, y: Int) = max(seaLevel, elevation[x, y])

    return Grid(region.width, region.height) { x, y ->
      val dzdx = (dry(x + 1, y) - dry(x - 1, y)) / (2.0 * metres)
      val dzdy = (dry(x, y + 1) - dry(x, y - 1)) / (2.0 * metres)
      sqrt(dzdx * dzdx + dzdy * dzdy)
    }
  }

  /**
   * Mean of [slope] over the cells that are above sea level, or over everything on a world with no land.
   *
   * Land only, because the sea floor is most of a half-water world and it is nearly flat once the shoreline
   * scarp has been clamped out. Averaging it in would drag the reference far below any real hillside and turn
   * a redistribution back into a discount.
   */
  private fun meanOverLand(slope: Grid, elevation: Grid, seaLevel: Double): Double {
    var sum = 0.0
    var count = 0
    for (i in slope.data.indices) {
      if (elevation.data[i] <= seaLevel) continue
      sum += slope.data[i]
      count++
    }
    return if (count == 0) slope.mean().coerceAtLeast(MIN_SLOPE) else (sum / count).coerceAtLeast(MIN_SLOPE)
  }

  /** Runoff from one cell, in cubic metres per second. */
  private fun runoffAt(precipitationMillimetres: Double, cellArea: Double): Double =
    max(0.0, precipitationMillimetres) / 1000.0 * params.runoffCoefficient * cellArea /
        Lakes.SECONDS_PER_YEAR

  /**
   * Turns each reach of the graph into a vector feature, and each confluence into a smoothing disc.
   *
   * Three transformations take the D8 path to a river:
   *
   * 1. **Corner cutting** removes the staircase. A D8 path only ever goes in eight directions, and left
   *    as it is the channel reads as a canal cut by someone with a set square.
   * 2. **Meandering** adds sinuosity, tapered to zero at both ends so the reach still meets its
   *    neighbours exactly.
   * 3. **Station attributes** are interpolated from the per-cell tables by *normalised position along
   *    the reach*, which stays a pure function of arc length - the requirement that makes the whole
   *    thing seam-free.
   *
   * A fourth then ends a sea reach where the ground a chunk builds meets the sea - see [shoreCrossing].
   */
  private fun buildFeatures(
    ctx: GenContext,
    region: CellRegion,
    ground: BaseHeightField,
    gauge: ChannelGauge,
    network: DrainageNetwork,
    discharge: Grid,
    graph: RiverGraph
  ): List<VectorFeature> {
    val metres = region.resolution.metresPerCell
    val seaLevel = ctx.config.seaLevel
    val nextId = FeatureIds.allocator(id)
    val features = ArrayList<VectorFeature>(graph.reachCount + graph.confluences.size)

    fun centreOf(cell: Int) = Vec2d(
      (region.minX + cell % region.width + 0.5) * metres,
      (region.minY + cell / region.width + 0.5) * metres
    )

    // A reach is a headwater when nothing flows into it. Only those taper: one below a confluence carries the
    // width of the water it was handed from the moment it begins.
    val fedReaches = HashSet<Int>()
    for (reach in graph.reaches) if (reach.downstream >= 0) fedReaches.add(reach.downstream)

    // What "a large discharge" means in this world, for the estuary lean: the median mouth of a sea-ending reach.
    val referenceDischarge = graph.reaches
      .filter { it.endsInSea }
      .map { discharge.data[it.cells[(it.cells.size - 2).coerceAtLeast(0)]] }
      .sorted()
      .let { if (it.isEmpty()) 0.0 else it[it.size / 2] }

    for (reach in graph.reaches) {
      val raw = runCatching { Polyline(reach.cells.map(::centreOf)) }.getOrNull() ?: continue
      // Only a reach with nothing above it may be dropped: any other is the way its tributaries reach the sea.
      val isHeadwater = reach.id !in fedReaches
      if (isHeadwater && raw.length < params.minReachLength) continue

      val cellCount = reach.cells.size

      // The coarse filled surface, kept for exactly one purpose now: the reach-wide longitudinal slope
      // the meander amplitude is confined by. That is a mean over kilometres and wants no sub-cell
      // fidelity, and the fill descends monotonically along every D8 path by construction, which makes
      // it the right surface to measure a gradient against.
      //
      // What it is no longer used for is the bed itself. It is a *kilometre* raster, and the chunk tier
      // lifts it plus up to 15-24 m of analytic detail - against a channel two metres deep. Wherever the
      // detail put the real ground below this surface there was nothing holding the water in, and the
      // river materialised as a slab of water standing above its own banks. See the corridor probe below.
      val coarseBed = DoubleArray(cellCount)
      var falling = Double.MAX_VALUE
      for (k in 0 until cellCount) {
        falling = min(falling, network.filled.data[reach.cells[k]])
        coarseBed[k] = falling
      }

      val flow = DoubleArray(cellCount) { discharge.data[reach.cells[it]] }

      val meanFlow = flow.average()
      val meanWidth = gauge.widthOf(meanFlow)
      val meanSlope = (coarseBed.first() - coarseBed.last()) / raw.length

      val wavelength = max(
        params.stationSpacing * MIN_WAVELENGTH_STATIONS,
        meanWidth * params.meanderWidthFactor
      )
      val amplitude = Meander.amplitudeFor(
        wavelength,
        meanSlope,
        params.meanderAmplitudeRatio,
        params.meanderConfinement,
        params.meanderAmplitudeCap
      )

      val fine = raw.chaikin(SMOOTHING_PASSES).resample(params.stationSpacing)
      val meanderSeed = GenRng.hash(ctx.seed, id.hash, reach.id.toLong())

      // One wavelength is the shortest distance a meander can fade to zero over without becoming the
      // kink `Meander` calls not optional, and the ceiling keeps a middle on a short reach. The old floor
      // of `minReachLength * 0.35` was 245 m against a 360 m wavelength - it flattened a whole meander at
      // each end of every short reach, which is most of them.
      val taper = min(
        fine.length * MAX_TAPER_FRACTION,
        max(wavelength * TAPER_WAVELENGTHS, fine.length * END_TAPER_FRACTION)
      )

      // A bend pushed inward past the line's own centre of curvature loops over itself, so a reach that crosses
      // itself is drawn again with less swing.
      val meandered = MEANDER_EASING.firstNotNullOfOrNull { ease ->
        fine.offsetLaterally { s -> Meander.offset(meanderSeed, s, fine.length, amplitude * ease, wavelength, taper) }
          .chaikin(SMOOTHING_PASSES)
          .resample(params.stationSpacing)
          .takeUnless { Meander.crossesItself(it, (wavelength * 3.0 / params.stationSpacing).toInt()) }
      } ?: fine

      // Only a reach that ends in the sea: cutting one that ends at a confluence would pull it off the
      // reach below, and the length floor is re-applied here rather than earlier because what is left after
      // the cut is what decides whether this is still a river or a smudge on the shoreline.
      val trimmed = if (reach.endsInSea) {
        val shore = FeatureEvaluator(ctx.features.query(meandered.bbox.expanded(MAX_MOUTH_EXTENSION + metres)))
        fun shoreGround(x: Double, y: Double) = shore.heightAt(x, y, ground.heightAt(x, y))

        val toTheSea = reachingTheSea(meandered, ::shoreGround, seaLevel)
        val mouth = shoreCrossing(toTheSea, ::shoreGround, seaLevel)
        // Hardly any of it is on land where its rivers meet right on the shore; they already reach the sea there.
        if (mouth < params.stationSpacing) continue
        if (isHeadwater && mouth < params.minReachLength) continue
        toTheSea.truncatedTo(mouth)
      } else {
        meandered
      }

      // Resampled once, here, and handed to the feature exactly as it stands. Everything below measures
      // against this line, and `resample` is not idempotent - see `LinearFeatures.river`'s `preResampled`.
      // Letting the factory resample again would cut the channel into a line a shade away from the one
      // whose corridor was probed, which is the whole of what the probe is for.
      val line = trimmed.resample(params.stationSpacing)
      if (line.vertexCount < 2) continue

      // Normalised position along the reach, which is what the per-cell tables are indexed by. Using the
      // pre-meander, pre-trim length is deliberate: it is a fixed number rather than one that shifts with
      // the offset being computed, so the mapping stays a pure function of arc length - and a trimmed
      // mouth then lands part-way through the tables instead of stretching them over a shorter channel.
      val span = fine.length.coerceAtLeast(1e-9)
      fun positionOf(s: Double) = (s / span).coerceIn(0.0, 1.0) * (cellCount - 1)
      fun flowAt(s: Double) = Tables.linear(flow, positionOf(s))

      // Pool and riffle. Discharge only changes at a confluence, so a reach between two junctions came
      // out the same width to the metre for its whole length; this is the term that gives it structure.
      // One-sided and upward only - see `channelWidthVariation` for why a symmetric one would take the
      // narrowest channels back under the floor that stops them flickering.
      val riffleSeed = GenRng.hash(ctx.seed, id.hash, reach.id.toLong(), POOL_SEED_SALT)
      val pulse = max(params.stationSpacing * 4.0, wavelength * params.channelWidthWavelength)
      fun riffle(s: Double) =
        (0.5 + 0.5 * Noise.gradient2d(riffleSeed, s / pulse, POOL_PHASE)).coerceIn(0.0, 1.0)

      // Width and shoulder share one factor, for `roadFeature`'s reason: a way that opens out opens out
      // entire, and separate fields would give a channel widest where its floodplain is narrowest. Depth
      // takes the *inverse*, because a pool is deep and narrow where a riffle is wide and shallow - which
      // is what makes the two read as one structure rather than as two unrelated noises.
      //
      // Both ends then bend that: a headwater fades the riffle in from nothing and starts in a narrow
      // floodplain, and a sea-ending reach opens out into its own mouth. See RiverEnds. Neither ever takes
      // the width under the gauge's floor - the source holds *at* it and the mouth only widens.
      fun sourceAt(s: Double) =
        if (isHeadwater) RiverEnds.sourceProgress(s, params.sourceTaperLength) else 1.0

      val mouth = if (reach.endsInSea) {
        val last = (cellCount - 2).coerceAtLeast(0)
        val first = (last - ceil(MOUTH_GRADIENT_METRES / metres).toInt()).coerceAtLeast(0)
        val run = (last - first) * metres
        val gradient = if (run > 0.0) ((coarseBed[first] - coarseBed[last]) / run).coerceAtLeast(0.0) else 0.0
        val mouthFlow = flowAt(line.length)
        RiverEnds.mouthFor(
          seed = GenRng.hash(ctx.seed, id.hash),
          reachId = reach.id,
          widthAtMouth = gauge.widthOf(mouthFlow),
          reachLength = line.length,
          mouthGradient = gradient,
          discharge = mouthFlow,
          referenceDischarge = referenceDischarge,
          params = params
        )
      } else {
        RiverEnds.Mouth.NONE
      }
      fun mouthAt(s: Double) = mouth.factorAt(line.length - s)

      fun widthAt(s: Double) =
        gauge.widthOf(flowAt(s)) * (1.0 + params.channelWidthVariation * riffle(s) * sourceAt(s)) * mouthAt(s)
      fun shoulderAt(s: Double): Double {
        val source = sourceAt(s)
        val narrowing = params.sourceShoulderShare + (1.0 - params.sourceShoulderShare) * source
        val open = gauge.shoulderOf(flowAt(s)) * (1.0 + params.channelWidthVariation * riffle(s) * source)
        return max(widthAt(s), open * narrowing * mouthAt(s))
      }
      fun depthAt(s: Double) =
        gauge.depthOf(flowAt(s)) * (1.0 + params.poolDepthShare * (1.0 - riffle(s)))

      // The bed, cut into the ground a chunk will actually build rather than into a kilometre raster.
      //
      // The running minimum keeps `checkRiverBedsDescend` true over a surface that is not itself
      // monotone, and it is forced rather than chosen: under "descends **and** stays under the ground"
      // it is the largest sequence that qualifies. Where the detailed ground rises against the flow the
      // bed holds level, which is a pool - physically right rather than a workaround. Incision is bounded
      // by twice the local relief, and on a floodplain `WorldHeightField`'s roughness term collapses to a
      // fraction of its amplitude, so that is metres; in hills the river cuts a gorge, which is correct.
      // Against the ground **as already carved**, not against the bare heightfield.
      //
      // The base field is the analytic surface before any vector feature touches it, and by the time
      // hydrology runs the glacial stage has cut troughs, fjords and cirques into it that are tens of
      // metres deep. Probing the bare field put the bed above the floor of every trough a river runs
      // along - which is the same defect as reading the kilometre raster, arrived at from the other side,
      // and the bank invariant caught it on eleven of twelve sweep worlds.
      //
      // `ctx.features` is this stage's scoped view, so what it returns is exactly the features hydrology
      // is allowed to see: everything from tectonics through glacial, and nothing this stage or a later
      // one has produced. Features that arrive afterwards - oxbows, ponds, alluvium, roads, town grading -
      // are out of reach by construction, and are the invariant's business to skip rather than this one's.
      val carved = TiledFeatureEvaluator(
        ctx.features.query(line.bbox.expanded(gauge.shoulderOf(meanFlow) + params.bankContainment + metres))
      )

      val floor = DoubleArray(line.vertexCount) { k ->
        val s = line.arcLengthAt(k)
        corridorFloor(ground, carved, line, s, corridorReach(widthAt(s), shoulderAt(s))) -
            params.bedFreeboard
      }
      val bed = descendingBed(floor, line)

      // Read back by station, not by share of the length: a resample leaves shorter chords in the bends than on
      // the straights, and over a long reach a share drifts stations away from the ground its bed was probed at.
      val bedSpan = line.length.coerceAtLeast(1e-9)
      fun bedAt(s: Double) = Tables.linear(bed, line.stationParamAt(s.coerceIn(0.0, bedSpan)))

      // Unit stream power, `omega = gamma Q S / w` in W/m2, which is what decides whether a reach can
      // move gravel, only sand, or nothing at all. Stored as a continuous quantity rather than as a
      // material code because the station table interpolates with Catmull-Rom, and a spline through
      // discrete class codes overshoots past the end classes and smears every boundary. It also keeps
      // the palette decision in `voxel/`, where the other cover thresholds already live.
      //
      // Measured over a window rather than per station, and that is load-bearing: the running minimum
      // above leaves exactly flat stretches wherever it holds, and a per-station slope reads zero across
      // every one of them - which would class the whole reach as silt.
      fun bedSlopeAt(s: Double): Double {
        val window = params.stationSpacing * SLOPE_WINDOW_STATIONS
        val lo = (s - window).coerceAtLeast(0.0)
        val hi = (s + window).coerceAtMost(bedSpan)
        val run = hi - lo
        return if (run <= 0.0) 0.0 else ((bedAt(lo) - bedAt(hi)) / run).coerceAtLeast(0.0)
      }

      // Both terms scale off the reach's own width, so a creek and a trunk get the same channel *character*
      // rather than the same number of metres of it. The wavelength floor is four voxels: below that the
      // wobble is finer than the grid can draw and turns into noise on the bank rather than a shape.
      val shape = Profiles.ChannelShape(
        thalwegOffset = params.thalwegOffset,
        bendScale = params.meanderBendScale,
        roughness = meanWidth * params.bankRoughness,
        roughnessWavelength = max(
          ctx.config.voxelSize * 4.0,
          meanWidth * params.bankRoughnessWavelength
        ),
        seed = GenRng.hash(ctx.seed, id.hash, reach.id.toLong(), BANK_SEED_SALT)
      )

      features.add(
        LinearFeatures.river(
          id = nextId(),
          centerline = line,
          shape = shape,
          stationSpacing = params.stationSpacing,
          preResampled = true,
          bedElevation = { s -> bedAt(s) },
          width = { s -> widthAt(s) },
          depth = { s -> depthAt(s) },
          shoulder = { s -> shoulderAt(s) },
          // The *unvaried* gauge depth, deliberately: a pool deepens the bed under a level surface
          // instead of dipping the surface itself, which is what a river does and what a varying depth
          // here would undo.
          waterElevation = { s -> bedAt(s) - gauge.depthOf(flowAt(s)) * params.channelFreeboard },
          streamPower = { s -> WATER_SPECIFIC_WEIGHT * flowAt(s) * bedSlopeAt(s) / widthAt(s) }
        )
      )
    }

    for (cell in graph.confluences) {
      val flow = discharge.data[cell]
      val width = gauge.widthOf(flow)
      val depth = gauge.depthOf(flow)
      val radius = max(params.stationSpacing, width * params.confluenceRadiusFactor)

      // Against the same detailed ground the reaches are now cut into, not against the coarse raster.
      // With the reaches typically below the filled surface, a bowl floored off `network.filled` would
      // stand as a hump in the middle of every junction - which is the crease this bowl exists to
      // remove, inverted. Probed radially rather than across a corridor, because a confluence has no
      // single direction.
      val centre = centreOf(cell)
      var low = Double.MAX_VALUE
      for (j in 0 until CONFLUENCE_PROBES) {
        val angle = 2.0 * PI * j / CONFLUENCE_PROBES
        val at = centre + Vec2d(cos(angle), sin(angle)) * corridorReach(width, gauge.shoulderOf(flow))
        low = min(low, ground.heightAt(at.x, at.y))
      }
      val floor = low - params.bedFreeboard - depth

      features.add(
        PointFeature(
          id = nextId(),
          kind = FeatureKind.RIVER_CONFLUENCE,
          center = centre,
          radius = radius,
          // A shallow bowl whose rim reaches back up to the bank top. Stamped above both reaches, so it
          // replaces the crease that `min` of two parabolic channels leaves along the bisector of the Y.
          profile = RadialProfiles.bowl(floor, depth, radius, exponent = 2.0)
        )
      )
    }

    return features
  }

  /**
   * The corridor floor made to descend, without the flat stretches a running minimum leaves.
   *
   * A running minimum is the obvious way to satisfy `checkRiverBedsDescend` against a surface that is not
   * itself monotone, and it was the first thing here. It is also wrong in a way that shows: it **holds**
   * its last value across every rise, so on a detailed surface the bed comes out as a staircase of long
   * level pounds. Measured on the reference world, 38% of all channel length had a gradient under
   * 0.01 m/km - which `ProbeMain` reports, in those words, as *reads as a canal*. The old code did not
   * have the problem only because it ran over the depression-filled raster, which descends by construction,
   * so the minimum never actually latched.
   *
   * So the envelope is kept and then **interpolated across**: between two stations where it genuinely
   * touches the corridor floor, the bed runs straight from one to the other instead of sitting flat and
   * then stepping. That is still monotonically descending, because the touch points are, and it is still
   * under the ground the whole way - between two touches the floor is at or above the earlier touch's
   * value, and a line falling from that value to a lower one stays under it. The cost is a slightly deeper
   * cut mid-span, which is a pool between two riffles and reads as a river rather than as a lock.
   *
   * The run after the last touch has nothing to aim at and stays level, which is the mouth.
   */
  private fun descendingBed(floor: DoubleArray, line: Polyline): DoubleArray {
    val bed = DoubleArray(floor.size)
    if (floor.isEmpty()) return bed

    // The lower envelope, and the stations where it is the floor itself rather than a memory of one.
    val touches = ArrayList<Int>()
    var running = Double.MAX_VALUE
    for (k in floor.indices) {
      if (floor[k] <= running) {
        running = floor[k]
        touches.add(k)
      }
      bed[k] = running
    }

    for (t in 0 until touches.size - 1) {
      val from = touches[t]
      val to = touches[t + 1]
      if (to - from < 2) continue

      val startS = line.arcLengthAt(from)
      val span = line.arcLengthAt(to) - startS
      if (span <= 0.0) continue

      for (k in from + 1 until to) {
        val f = (line.arcLengthAt(k) - startS) / span
        bed[k] = bed[from] + (bed[to] - bed[from]) * f
      }
    }

    return bed
  }

  /**
   * How far either side of the centreline the corridor is probed, for a channel of a given width.
   *
   * Half the width, plus the largest of three things it has to clear: [HydrologyParams.bankContainment],
   * the profile's own bank wobble with a margin, and a share of the floodplain.
   *
   * The wobble is what the probe must get outside of - inside it a sample lands on the carved bed and
   * reports it as bank, which is the bed measuring itself. The floodplain term is what stops a river being
   * *perched*: measured over a few metres either side, a channel crossing a moraine finds only the ridge
   * it is standing on and grades its bed to the crest, leaving the water twenty metres above ground a
   * stone's throw away. A river grades to the land it drains, not to the ridge it happens to cross, and
   * `shoulderOf` is already that land - the floodplain half-width.
   */
  private fun corridorReach(width: Double, shoulder: Double): Double =
    width * 0.5 + max(
      max(params.bankContainment, width * params.bankRoughness * BANK_WOBBLE_CLEARANCE),
      shoulder * params.floodplainShare
    )

  /**
   * Lowest ground across the channel corridor at one station.
   *
   * A **lower envelope** rather than a single centreline sample, and that is what makes the running
   * minimum above behave. Sampling only the centre would let a bank sitting in a detail-noise dip stand
   * below the bed that was derived beside it - which is precisely the failure this whole probe exists to
   * remove, merely moved from the kilometre scale to the metre one. Taking the minimum across the
   * corridor also varies less from station to station than a centre sample would, so the running minimum
   * has less to latch onto and incises less.
   *
   * [reach] is the half-width probed either side: the wetted half-width plus [HydrologyParams.bankContainment],
   * so the outermost samples land outside the bank rather than inside it.
   */
  private fun corridorFloor(
    ground: BaseHeightField,
    carved: TiledFeatureEvaluator,
    line: Polyline,
    s: Double,
    reach: Double
  ): Double {
    val at = line.pointAt(s)
    val normal = line.tangentAt(s).perpendicular()

    // Enough samples that no two are further apart than `bedProbeGap`, and never fewer than
    // `bedProbeSamples`. A fixed count is wrong for a corridor whose width spans an order of magnitude:
    // five across a 3 m creek is dense, and five across a 44 m trunk leaves eleven-metre holes through
    // which a valley edge falls unseen - which is exactly how a 600 km world came back with a river
    // carrying its water twenty metres over ground the probe had stepped straight past.
    val span = reach * 2.0
    val needed = ceil(span / params.bedProbeGap).toInt() + 1
    val samples = max(params.bedProbeSamples, if (needed % 2 == 0) needed + 1 else needed)

    var low = Double.MAX_VALUE
    for (j in 0 until samples) {
      // -1 at one bank, +1 at the other, and exactly 0 on the centreline because the count is odd.
      val t = -1.0 + 2.0 * j / (samples - 1)
      val p = at + normal * (t * reach)
      low = min(low, carved.heightAt(p.x, p.y, ground.heightAt(p.x, p.y)))
    }

    return low
  }

  /**
   * Arc length at which [line] last leaves dry land, or its whole length if it never does.
   *
   * ### Why a reach has to be cut back at all
   *
   * A reach ends at the cell it flows into, and [Reach.cells] includes that cell - which is what makes two
   * reaches meet exactly at their confluence. At the coast there is nothing on the other side to meet, so
   * that last cell is simply open water, and the channel is drawn, carved and filled up to a whole cell
   * beyond the shore. On a kilometre grid that was measured at a median of 600 m and up to 1.3 km of river
   * lying over the sea.
   *
   * ### Why the cut is against the ground a chunk builds and not the kilometre surface
   *
   * It used to be the bicubic `ELEVATION`, on the argument that the map inked the same field. Chunk generation
   * does not: it lifts that field *plus* `WorldHeightField`'s detail and every height feature, and on a coastal
   * shelf rising a metre per hundred a couple of metres of detail moves the waterline by hundreds of metres. Cut
   * at the coarse crossing, 21 of the 34 sea mouths on the server's world stopped more than 50 m short of the
   * water a player sees, median 100 m and up to 410 m: a river ending in a pond with a meadow between it and
   * the sea. [ground] is the surface the chunk tier builds, as far as this stage can see it, and the map now
   * draws its sea from the same surface.
   *
   * The crossing is bisected rather than interpolated: two stations are sixty metres apart, and the detail
   * noise is not straight over that span.
   *
   * Walking back from the end rather than forward from the start finds the *last* crossing, so a channel
   * running out along a spit is cut where it finally enters the sea and not where it first touched it.
   */
  private fun shoreCrossing(line: Polyline, ground: (Double, Double) -> Double, seaLevel: Double): Double {
    fun heightAbove(point: Vec2d) = ground(point.x, point.y) - seaLevel

    var last = line.vertexCount - 1
    while (last >= 0 && heightAbove(line.points[last]) <= 0.0) {
      last--
    }

    if (last < 0) return 0.0
    if (last == line.vertexCount - 1) return line.length

    var dry = 0.0
    var wet = 1.0
    val from = line.points[last]
    val to = line.points[last + 1]
    repeat(CROSSING_BISECTIONS) {
      val mid = (dry + wet) / 2.0
      if (heightAbove(from + (to - from) * mid) > 0.0) dry = mid else wet = mid
    }

    return line.arcLengthAt(last) + dry * (line.arcLengthAt(last + 1) - line.arcLengthAt(last))
  }

  /**
   * [line], carried on downhill until it reaches the sea, where routing left it on dry ground.
   *
   * Routing ends a sea reach at the centre of the first ocean *cell*, and the coarse surface is below sea level
   * there. The detailed ground need not be: the shore it builds can lie further out than the centre of that cell,
   * and then the reach ends on land however it is cut. So the channel walks on from its end, a station at a time,
   * each step towards the lowest ground within [MOUTH_FAN_RADIANS] of the way it was going - the way the water
   * would run - until the ground falls below sea level. If that takes more than [MAX_MOUTH_EXTENSION] the line is
   * returned as it was: the water has gone somewhere a straight walk cannot follow, and a channel ending inland
   * is a smaller fault than one ploughed across a headland.
   */
  private fun reachingTheSea(line: Polyline, ground: (Double, Double) -> Double, seaLevel: Double): Polyline {
    val points = line.points
    var at = points.last()
    if (ground(at.x, at.y) <= seaLevel) return line

    var heading = (at - points[points.size - 2]).normalized()
    val extended = ArrayList(points)
    val step = params.stationSpacing
    var travelled = 0.0

    while (travelled < MAX_MOUTH_EXTENSION) {
      var next = at + heading * step
      var lowest = ground(next.x, next.y)
      for (k in 1..MOUTH_FAN_STEPS) {
        for (side in intArrayOf(-1, 1)) {
          val candidate = at + heading.rotated(side * k * MOUTH_FAN_RADIANS / MOUTH_FAN_STEPS) * step
          val height = ground(candidate.x, candidate.y)
          if (height < lowest) {
            lowest = height
            next = candidate
          }
        }
      }

      heading = (next - at).normalized()
      extended.add(next)
      at = next
      travelled += step

      if (lowest <= seaLevel) return Polyline(extended)
    }

    return line
  }

  companion object {
    val ID = StageId("hydrology")

    /**
     * Floor on the derived channel threshold, in cubic metres per second.
     *
     * A world that is both tiny and arid can derive a threshold so low that every cell qualifies, and a raster
     * where every cell is a river is not a drainage network - it is a flooded plain with a graph over it, and
     * the feature count that comes out of it will exhaust memory before anybody looks at it.
     */
    const val MIN_CHANNEL_DISCHARGE = 0.02

    /** Slope floor for the channel-initiation term, so a dead-flat cell cannot divide by zero. */
    private const val MIN_SLOPE = 1e-4

    /** Keeps a reach's bank roughness independent of its meander, which is seeded from the same reach id. */
    private const val BANK_SEED_SALT = 0x42414e4bL

    private const val SMOOTHING_PASSES = 2

    /** Shares of the meander amplitude tried in turn until a reach does not cross itself. */
    private val MEANDER_EASING = doubleArrayOf(1.0, 0.7, 0.45, 0.25).toList()

    /**
     * Stations per meander wavelength, below which the offset geometry stops being a curve.
     *
     * `Polyline.offsetLaterally` moves vertices, so a wavelength spanning fewer than about this many of
     * them comes out as a zigzag. Ten, because `Meander`'s second octave runs at 0.41 of the wavelength and needs
     * about four stations of its own.
     */
    private const val MIN_WAVELENGTH_STATIONS = 10.0

    /** Ceiling on the end taper as a share of reach length, so a short reach keeps a middle. */
    private const val MAX_TAPER_FRACTION = 0.45

    /**
     * End taper as a multiple of the meander wavelength.
     *
     * Half a wavelength, and it was a whole one until the sinuosity was actually measured. The taper runs
     * from *both* ends, so a full wavelength against a reach of two or three costs most of the meander in
     * the very reaches short enough to need it - median sinuosity came back at 1.05 where the amplitude
     * asked for far more. Half a bend is enough to fade the offset to zero without the kink `Meander`
     * calls not optional, and it leaves a middle for the bend to happen in.
     */
    private const val TAPER_WAVELENGTHS = 0.5

    /** Its own salt, so the pool-riffle pulse does not land on the bank wobble or the meander. */
    private const val POOL_SEED_SALT = 0x504f4f4cL

    /** Arbitrary but fixed second coordinate, so the 2D noise field reads as one dimensional. */
    private const val POOL_PHASE = 0.61

    /** Radial probes around a confluence. Eight is enough to find the bank whichever way the Y points. */
    private const val CONFLUENCE_PROBES = 8

    /**
     * Margin on the bank wobble that the corridor probe must clear. See `corridorReach`.
     *
     * Above one so the probe lands outside the wobble rather than on its crest, and above the share the
     * bank invariant probes at, so the ground it checks is ground this stage actually measured.
     */
    private const val BANK_WOBBLE_CLEARANCE = 1.5

    /** Stations either side of a station over which the bed slope is measured. See `bedSlopeAt`. */
    private const val SLOPE_WINDOW_STATIONS = 5.0

    /** Metres above the mouth over which the run to the sea is measured, for the estuary lean. */
    private const val MOUTH_GRADIENT_METRES = 3_000.0

    /** Its own salt, so which way a cell drains shares nothing with the meanders. */
    private const val WANDER_SALT = 0x57414e44L

    /** Cells per edge of the tiles the routing ground is sampled in; one feature query each. */
    private const val GROUND_TILE = 32

    /** Halvings of the segment a sea mouth is found in. Twelve take sixty metres to about a centimetre. */
    private const val CROSSING_BISECTIONS = 12

    /**
     * Furthest a sea reach walks on past its routed end to find the water, in metres. One kilometre cell: routing
     * ended the reach in an ocean cell, so the sea the detailed ground builds is no further off than that.
     */
    private const val MAX_MOUTH_EXTENSION = 1000.0

    /** How far either side of its heading a mouth walking to the sea may turn per step, and in how many steps. */
    private const val MOUTH_FAN_RADIANS = PI / 3.0
    private const val MOUTH_FAN_STEPS = 3

    /** Specific weight of water in N/m3, for unit stream power. */
    private const val WATER_SPECIFIC_WEIGHT = 9810.0


    /** Fraction of a reach's length at each end over which the meander fades out. */
    private const val END_TAPER_FRACTION = 0.16
  }
}

