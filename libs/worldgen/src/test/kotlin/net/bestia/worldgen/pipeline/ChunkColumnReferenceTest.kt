package net.bestia.worldgen.pipeline

import net.bestia.worldgen.core.ChunkHeightSampler
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.ColumnHeights
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.derived.SightMask
import net.bestia.worldgen.vector.FeatureEvaluator
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PolylineFeature
import net.bestia.worldgen.vector.VectorFeature
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.worldgen.voxel.VoxelChunk
import java.util.Random
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The heights and the sight mask of real chunks against a reference that takes no shortcut.
 *
 * Every bit has to agree: a height that moves by a rounding error is a different world, and two chunks that skip
 * different features no longer meet at their border.
 */
class ChunkColumnReferenceTest {

  @Test
  fun `leaving out features that cannot reach a chunk changes no height`() {
    val sampler = ChunkHeightSampler(config, generated.base, generated.world.features)
    var leftOut = 0

    for (chunk in chunks) {
      val expected = referenceHeights(chunk)
      assertSameHeights(expected, sampler.heights(chunk, HALO), HALO, "chunk $chunk")
      leftOut += featuresAround(chunk).count { it.affectsHeight && !it.mayReach(areaOf(chunk)) }
    }

    assertTrue(leftOut > chunks.size, "only $leftOut features were left out over ${chunks.size} chunks")
  }

  @Test
  fun `the heights a world shares between passes are the reference too`() {
    for (chunk in chunks) {
      val expected = referenceHeights(chunk)

      assertSameHeights(expected, generated.columns.heights(chunk, 0), 0, "chunk $chunk without a halo")
      assertSameHeights(expected, generated.columns.heights(chunk, HALO), HALO, "chunk $chunk")
    }
  }

  @Test
  fun `a sight mask answers for every voxel of generated ground`() {
    var masks = 0
    var bytes = 0L

    for (chunk in chunks) {
      for (z in generated.contentSlabsOf(chunk.x, chunk.y)) {
        val voxels = generated.materializer.materialize(ChunkPos(chunk.x, chunk.y, z))
        val mask = SightMask.of(voxels)

        assertSameSight(voxels, mask)
        masks++
        bytes += mask.voxelBytes
      }
    }

    val perMask = bytes / masks
    val oneBitPerVoxel = config.chunkSize * config.chunkSize * config.chunkHeight / 8
    assertTrue(perMask < oneBitPerVoxel / 4, "a mask takes $perMask bytes, one bit per voxel takes $oneBitPerVoxel")
  }

  private fun assertSameHeights(expected: ColumnHeights, actual: ColumnHeights, halo: Int, where: String) {
    for (localY in -halo until config.chunkSize + halo) {
      for (localX in -halo until config.chunkSize + halo) {
        val want = expected[localX, localY]
        val got = actual[localX, localY]
        if (want.toRawBits() != got.toRawBits()) assertEquals(want, got, "$where, column ($localX, $localY)")
      }
    }
  }

  private fun assertSameSight(voxels: VoxelChunk, mask: SightMask) {
    for (localY in 0 until voxels.size) {
      for (localX in 0 until voxels.size) {
        for (localZ in 0 until voxels.height) {
          val fill = Occupancy.unsigned(voxels.occupancy[voxels.index(localX, localY, localZ)])
          val want = voxels[localX, localY, localZ].solid && fill >= SightMask.OPAQUE_FROM
          val got = mask.blocks(localX, localY, localZ)
          if (want != got) assertEquals(want, got, "${voxels.chunk}, voxel ($localX, $localY, $localZ)")
        }
      }
    }
  }

  /** Every feature the index names, evaluated at every column. */
  private fun referenceHeights(chunk: ChunkPos): ColumnHeights {
    val evaluator = FeatureEvaluator(featuresAround(chunk))

    return ColumnHeights.build(chunk, config.chunkSize, HALO) { localX, localY ->
      val (worldX, worldY) = config.columnCenter(chunk, localX, localY)
      evaluator.heightAt(worldX, worldY, generated.base.heightAt(worldX, worldY))
    }
  }

  private fun featuresAround(chunk: ChunkPos): List<VectorFeature> {
    return generated.world.features.query(areaOf(chunk))
  }

  private companion object {
    const val HALO = 1
    const val PER_KIND = 12

    /** Metres past a corridor to look as well, because its edge is where leaving a line out could go wrong. */
    const val PAST_THE_EDGE = 60.0

    val config = WorldConfig(seed = 7L, widthCells = 128, heightCells = 128)

    val generated: GeneratedWorld by lazy { TestWorlds.get(config) }

    fun areaOf(chunk: ChunkPos) = config.chunkBounds(chunk).expanded(HALO * config.voxelSize)

    /** Ground in and beside some features of every kind that shapes it, over caves, and anywhere else. */
    val chunks: List<ChunkPos> by lazy {
      val random = Random(5)
      val metres = config.widthMetres
      val chunkMetres = config.chunkSize * config.voxelSize
      val shaping = generated.world.features.all()
        .filter { it.affectsHeight || it.kind == FeatureKind.CAVE_PASSAGE || it.kind == FeatureKind.CAVE_ENTRANCE }
        .groupBy { it.kind }

      for (kind in listOf(FeatureKind.ROAD, FeatureKind.RIVER_CHANNEL, FeatureKind.KNOLL, FeatureKind.CAVE_PASSAGE)) {
        assertTrue(kind in shaping, "seed ${config.seed} has no $kind to look at; pick another one")
      }

      val beside = shaping.values.flatMap { ofKind -> ofKind.shuffled(random).take(PER_KIND).map { placeBeside(it, random) } }
      val anywhere = List(40) { random.nextDouble() * metres to random.nextDouble() * metres }

      (beside + anywhere)
        .map { (x, y) -> ChunkPos(floor(x / chunkMetres).toInt(), floor(y / chunkMetres).toInt()) }
        .distinct()
    }

    fun placeBeside(feature: VectorFeature, random: Random): Pair<Double, Double> {
      if (feature !is PolylineFeature) {
        val box = feature.bbox
        return box.minX + random.nextDouble() * box.width to box.minY + random.nextDouble() * box.height
      }

      val point = feature.centerline.points[random.nextInt(feature.centerline.vertexCount)]
      val aside = feature.corridorWidthMax + PAST_THE_EDGE
      return point.x + (random.nextDouble() * 2 - 1) * aside to point.y + (random.nextDouble() * 2 - 1) * aside
    }
  }
}
