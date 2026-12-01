package net.bestia.worldgen.atonement

import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.core.FloatLayer
import net.bestia.worldgen.core.IntLayer
import net.bestia.worldgen.core.LayerId
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.pipeline.WorldParams
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.vector.Vec2d
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Shrines on the genesis-sized worlds other tests already build, so this class generates nothing of its own. */
class AtonementShrineStageTest {

  private val params = WorldParams.DEFAULT.atonementShrine

  @Test
  fun `every world holds four shrines`() {
    for (world in worlds) {
      assertEquals(params.count, AtonementShrines.of(world).size, "seed ${world.config.seed}")
    }
  }

  @Test
  fun `the shrines stand further from every settlement than most of the land`() {
    for (world in worlds) {
      val landRemoteness = landCentres(world).map { distanceToNearestSettlement(world, it) }.sorted()
      val shrines = markersOf(world).sortedBy { it.attribute(AtonementShrineChannels.INDEX) }
      val remoteness = shrines.map { distanceToNearestSettlement(world, it.position) }
      val report = "seed ${world.config.seed}: shrines ${remoteness.map { it.toInt() }}, land p50 " +
        "${percentile(landRemoteness, 50)} p75 ${percentile(landRemoteness, 75)} p90 ${percentile(landRemoteness, 90)} " +
        "p95 ${percentile(landRemoteness, 95)} max ${landRemoteness.last().toInt()}"

      assertTrue(remoteness.first() >= percentile(landRemoteness, 95), report)
      assertTrue(remoteness.all { it >= percentile(landRemoteness, 75) }, report)
      for ((shrine, metres) in shrines.zip(remoteness)) {
        assertEquals(metres, shrine.attribute(AtonementShrineChannels.REMOTENESS), 1e-6)
      }
    }
  }

  private fun percentile(sorted: List<Double>, percent: Int): Int {
    return sorted[sorted.size * percent / 100].toInt()
  }

  @Test
  fun `shrines keep apart`() {
    for (world in worlds) {
      val shrines = markersOf(world)
      for (a in shrines) for (b in shrines) {
        if (a === b) continue
        assertTrue(a.position.distanceTo(b.position) >= params.minShrineSpacing, "two shrines close on seed ${world.config.seed}")
      }
    }
  }

  @Test
  fun `shrines stand on dry land`() {
    for (world in worlds) {
      val elevation = world.world.layers.require<FloatLayer>(LayerId.ELEVATION)
      for (shrine in markersOf(world)) {
        val at = shrine.position
        assertTrue(elevation.sampleBilinear(at.x, at.y) - world.config.seaLevel >= params.freeboard, "shrine is wet")
      }
    }
  }

  @Test
  fun `shrines keep clear of Empyrite Seeds`() {
    for (world in worlds) {
      val seeds = world.world.features.all().filter { it.kind == FeatureKind.EMPYRITE_SEED }.filterIsInstance<PointMarker>()
      for (shrine in markersOf(world)) {
        assertTrue(seeds.all { it.position.distanceTo(shrine.position) >= params.seedClearance }, "shrine by a seed")
      }
    }
  }

  private fun markersOf(world: GeneratedWorld): List<PointMarker> {
    return world.world.features.all().filter { it.kind == FeatureKind.ATONEMENT_SHRINE }.filterIsInstance<PointMarker>()
  }

  private fun distanceToNearestSettlement(world: GeneratedWorld, at: Vec2d): Double {
    return world.world.features.all()
      .filter { it.kind == FeatureKind.SETTLEMENT }
      .filterIsInstance<PointMarker>()
      .minOf { it.position.distanceTo(at) }
  }

  private fun landCentres(world: GeneratedWorld): List<Vec2d> {
    val biome = world.world.layers.require<IntLayer>(LayerId.BIOME)
    val elevation = world.world.layers.require<FloatLayer>(LayerId.ELEVATION)
    val metres = world.config.baseResolution.metresPerCell
    val out = ArrayList<Vec2d>()
    for (y in 0 until world.config.heightCells) for (x in 0 until world.config.widthCells) {
      if (Biome.entries[biome[x, y]].isWater || elevation[x, y] <= world.config.seaLevel) continue
      out.add(Vec2d((x + 0.5) * metres, (y + 0.5) * metres))
    }
    return out
  }

  private companion object {

    val worlds: List<GeneratedWorld> by lazy {
      listOf(3L, 7L).map { TestWorlds.get(WorldConfig(seed = it, widthCells = 128, heightCells = 128)) }
    }
  }
}
