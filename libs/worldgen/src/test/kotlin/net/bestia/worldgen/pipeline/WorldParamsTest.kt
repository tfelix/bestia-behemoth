package net.bestia.worldgen.pipeline

import net.bestia.worldgen.geo.DetailParams
import net.bestia.worldgen.geo.TectonicsParams
import net.bestia.worldgen.civ.HabitabilityParams
import net.bestia.worldgen.civ.Culture
import net.bestia.worldgen.civ.SettlementParams
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * The four places one number is read by two stages, and therefore the four places a params file would otherwise
 * introduce a silent disagreement.
 *
 * Every one of these agreed for free while all of them defaulted, which is why none of them had a test. Making
 * the params reachable is exactly what removes that guarantee: set the tectonic ocean margin from a file and
 * erosion would go on reapplying the *default* depth, so the margin it restores after two hundred timesteps is
 * not the margin tectonics carved. `WorldParams.resolved` forwards each from the field that owns it, and these
 * are the assertions that say so.
 *
 * Written to fail against a `resolved` that returns `this`, which is the shape the bug would take.
 */
class WorldParamsTest {

  /**
   * The defaults survive their own `require`s.
   *
   * Trivial-looking, and it earned its place the hard way: a params field was added whose default sat
   * outside the bound the same commit asserted on it, so [WorldParams.DEFAULT] threw from its own static
   * initialiser. Every one of the two hundred-odd tests that builds a world then failed with
   * `NoClassDefFoundError: Could not initialize class WorldParams` - fifty-two unrelated red classes, not
   * one of which named the field or the bound.
   *
   * `DEFAULT` being constructible is the precondition for most of this suite and nothing asserted it
   * directly. Reading a single field forces the initialiser, so this fails as itself rather than as a
   * cascade.
   */
  @Test
  fun `the default params satisfy their own validation`() {
    assertNotEquals(0L, WorldParams.DEFAULT.resolved.version)
  }

  @Test
  fun `erosion reapplies the ocean margin tectonics carved`() {
    val params = WorldParams(tectonics = TectonicsParams(oceanBorderDepth = 900.0, oceanBorderWobble = 1_500.0))

    assertEquals(900.0, params.resolved.erosion.oceanBorderDepth)
    assertEquals(1_500.0, params.resolved.erosion.oceanBorderWobble)
  }

  @Test
  fun `settlement scores sites against the habitability terms the layer was built with`() {
    val params = WorldParams(habitability = HabitabilityParams(culture = Culture.SEAFARING))

    assertEquals(Culture.SEAFARING, params.resolved.settlement.habitability.culture)
  }

  @Test
  fun `the town stage predicts the grading the settlement stage will apply`() {
    val params = WorldParams(settlement = SettlementParams(maxCut = 11.0, maxFill = 7.0))

    assertEquals(11.0, params.resolved.town.grading.maxCut)
    assertEquals(7.0, params.resolved.town.grading.maxFill)
  }

  @Test
  fun `the town stage samples the same detail noise the chunk tier will`() {
    // The sharpest of the four: WorldGround predicts a building's floor from its own WorldHeightField, so a
    // disagreement here puts every building in the world slightly off the ground.
    val params = WorldParams(detail = DetailParams(amplitude = 12.0, wavelength = 300.0))

    assertEquals(12.0, params.resolved.town.detail.amplitude)
    assertEquals(300.0, params.resolved.town.detail.wavelength)
  }

  @Test
  fun `a forwarded value reaches the version, so a propagation can never be invisible`() {
    // The versions are computed from `resolved`, not from the declared fields. Were they computed from the
    // declared ones, changing tectonics' margin would move tectonics' digest and leave erosion's alone - and
    // the cache would serve an erosion pass that ran with different numbers.
    val plain = WorldParams()
    val deeper = WorldParams(tectonics = TectonicsParams(oceanBorderDepth = 900.0))

    assertNotEquals(plain.version, deeper.version)
    assertNotEquals(
      plain.resolved.erosion.digest().value,
      deeper.resolved.erosion.digest().value,
      "erosion's own digest has to move, or its cache key does not"
    )
  }

  @Test
  fun `the chunk tier reaches a version at all`() {
    // It reached none before this existed: the chunk cache key is (seed, pipelineVersion, chunk), and the
    // detail noise, the rock column and the droplet field were invisible to all three version numbers.
    val plain = WorldParams()

    assertNotEquals(
      plain.chunkTierVersion,
      WorldParams(detail = DetailParams(amplitude = 12.0)).chunkTierVersion
    )
    assertNotEquals(
      StandardWorld.pipeline(config()).pipelineVersion,
      StandardWorld.pipeline(config(), WorldParams(detail = DetailParams(amplitude = 12.0))).pipelineVersion,
      "a chunk-tier retune has to move pipelineVersion, or the chunk cache serves the old ground"
    )
  }

  @Test
  fun `the defaults are pinned`() {
    // Re-derived rather than attributed. This sum was stale while every per-class pin in `ParamsVersionTest`
    // was green, which is only possible for an input that test did not cover - and `NavParams` and
    // `VegetationStandParams` were the two it did not. Both are pinned there now, so whatever moves next
    // names the class that moved instead of leaving this number to report that something did.
    //
    // Both halves moved together when the streets were widened and the trees were kept out of yards, and
    // again when the shore was given a width and then a traced coastline: `TownParams` is world tier,
    // `ShoreParams` reaches both, and `ChunkMaterializer.VERSION` went to 4. A change that moved only one
    // of them would be the surprise.
    //
    // Both moved again when the rivers were rebuilt: `HydrologyParams` gained the corridor probe, the
    // pool-riffle terms and a forwarded `detail`, which is world tier, and `ChunkMaterializer.VERSION`
    // went to 5 for the river bed material, which is chunk tier. The world-tier half also carries the
    // cross-street removal from `StreetParams` landing in the same tree - an aggregate over every params
    // class cannot separate two changes that are both in it, which is the one thing this number is worse
    // at than `ParamsVersionTest`'s per-class pins. Re-derive it rather than adjust it if either moves.
    //
    // Only the chunk tier moved when grassland began wearing through to dirt: `ChunkMaterializer.VERSION` 6.
    // And again when a submerged column began always keeping a voxel of its water: `ChunkMaterializer.VERSION` 7.
    // Only the world tier moved when the nav lattice went to 4 km and learned to count climbing: `NavParams`.
    // And again when boss dens came to the wilds: `SpawnerParams` gained the wild chance and the level bonus.
    // Only the chunk tier moved when the roads were surfaced: `ChunkMaterializer.VERSION` 8.
    // And again when surface boundaries stopped being ruler lines at player scale: `ChunkMaterializer.VERSION` 9.
    // Both moved when rivers began tapering at the source and opening into estuaries (`HydrologyParams`, world
    // tier) and boulders, stones and sticks were scattered (`LootScatterParams`, `ChunkMaterializer.VERSION` 10).
    // Only the world tier moved when hills were woven into the open country: `KnollParams`.
    // Both moved for the set dressing: `DressingParams` (world tier) and `ChunkMaterializer.VERSION` 11.
    // Only the chunk tier moved when resin was scattered under the conifers: `LootScatterParams` and
    // `ChunkMaterializer.VERSION` 12.
    // Only the world tier moved when abandoned camps were set beside the wild roads: `DressingParams`.
    // Only the world tier moved when treasure caches were buried: `TreasureParams`.
    // Only the chunk tier moved when sand was scattered on the beaches: `LootScatterParams` and
    // `ChunkMaterializer.VERSION` 17.
    // Both moved when battlefields were strewn with bones and held caches by their dead: `TreasureParams` and
    // `ChunkMaterializer.VERSION` 18.
    // Only the world tier moved when POIs got a count and kept apart: `PoiParams.poiClearance`.
    // Only the world tier moved when Empyrite Seeds were placed: `EmpyriteSeedParams`.
    // Only the world tier moved when the Shrines of Atonement were placed: `AtonementShrineParams`.
    // Only the world tier moved when gold was split into motherlodes, veins and placer: `ResourceParams.gold`.
    // Only the world tier moved when fallen soldiers were marked on battlefields and ruins: `DressingParams`.
    // Both halves moved when woods got a 700 m wood scale and a stand scale inside it: `VegetationParams`.
    // Only the world tier moved when oxbows came to sit on level ground: `PondParams`.
    // Only the world tier moved when rivers got tributaries and winding valleys: `HydrologyParams` and
    // `ErosionParams`.
    // Only the world tier moved when a bridge began to lie along its road: `SettlementParams.bridgeDiagonal`.
    // Only the world tier moved when lighthouses came to the real shore: `HistoryParams.lighthouseRange`.
    // Only the world tier moved when torches came to the paved streets of towns: `DressingParams`.
    assertEquals(-4_935_159_141_360_673_381L, WorldParams.DEFAULT.version, "re-pin: the world tuning moved")
    // Pinned as a pair so each half stays checkable: a world-tier retune has to move the number above and
    // leave this one alone, and a chunk-tier one the reverse. This is the half the chunk cache is keyed on.
    // Moved with `ChunkMaterializer.VERSION` 19, when POIs stopped being props, and with `LootScatterParams` and
    // `ChunkMaterializer.VERSION` 20, when amethyst was scattered in the mountains.
    // Moved with `GroundCoverParams.forageShare`, when forage patches began growing among the herbs.
    // Moved with `ChunkMaterializer.VERSION` 21, when the Shrines of Atonement were built.
    // Moved with `ChunkMaterializer.VERSION` 22, with the vegetation patch field above.
    // Moved with `ChunkMaterializer.VERSION` 23, when town buildings were kept out of the water, and 24, when
    // fields began to keep clear of houses and ways.
    // Moved with `ChunkMaterializer.VERSION` 25, when a town's streets became the edges of its quarters, and 26,
    // when its plots were laid along them.
    // Moved with `ChunkMaterializer.VERSION` 27, when quarters became uneven and houses stepped back unevenly, and
    // 28, when close corners were drawn into crossings.
    // Moved with `ChunkMaterializer.VERSION` 29, when streets began to bend, and 30, when blind stubs and sharp
    // forks were taken out.
    // Moved with `ChunkMaterializer.VERSION` 31, when the square turned to face its roads and took grand plots.
    // Moved with `ChunkMaterializer.VERSION` 32, when towns bridged their river and streets went on as lanes.
    // Moved with `ChunkMaterializer.VERSION` 33, when streets blind at the water went and lanes were thinned.
    // Moved with `ChunkMaterializer.VERSION` 34, when a road's gap at a river shrank to the channel's width.
    // Moved with `ChunkMaterializer.VERSION` 35, when bridges were laid along the grid.
    // Moved with `ChunkMaterializer.VERSION` 36, when long streets ran straight and turned at one end.
    // Moved with `ChunkMaterializer.VERSION` 37, when a town took the heaviest road of a shared corridor as its street.
    // Moved with `ChunkMaterializer.VERSION` 38, when every bridge deck was laid along the grid.
    // Moved with `ChunkMaterializer.VERSION` 39, when big junctions opened into small places.
    // Moved with `ChunkMaterializer.VERSION` 40, when fields became strips in blocks on the grid.
    // Moved with `ChunkMaterializer.VERSION` 41, when a stretch two routes share became one road.
    // Moved with `ChunkMaterializer.VERSION` 42, when fields were cut to every size and cleared of trees.
    // Moved with `ChunkMaterializer.VERSION` 43, when a town got half as much field and none that stands alone.
    // Moved with `ChunkMaterializer.VERSION` 44, when slivers, strays and small fields went and tracks joined up.
    // Moved with `ChunkMaterializer.VERSION` 45, when a lot could take a house with an L or a T for a plan.
    // Moved with `ChunkMaterializer.VERSION` 46, when landmarks took plots that hold them and houses every size.
    // Moved with `ChunkMaterializer.VERSION` 47, when the chunks began filling oxbows.
    // Moved with `ChunkMaterializer.VERSION` 48, when lakes reached their real shore and tombs moved out of town.
    // Moved with `ChunkMaterializer.VERSION` 49, when the strand came off the river banks.
    assertEquals(-4_005_146_871_082_943_945L, WorldParams.DEFAULT.chunkTierVersion, "re-pin: the chunk tier moved")
  }

  private fun config() = StandardWorld.demoConfig().copy(widthCells = 64, heightCells = 64)
}
