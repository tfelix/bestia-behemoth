package net.bestia.worldgen.vector

import kotlin.math.floor

/**
 * A [FeatureEvaluator] for points spread over a wide area, up to the whole world.
 *
 * A plain evaluator asks every one of its features about every point. Over a whole world that is features times
 * points, and both grow with the area: at 600 km the coast stage alone took three of a world's five minutes. This
 * one keeps an evaluator per tile, holding only the features that reach the tile. A feature does nothing outside its
 * bounding box and the tiles keep the stamp order, so every height is the same to the last bit.
 *
 * Not thread-safe, for the reason [FeatureEvaluator] is not.
 */
class TiledFeatureEvaluator(features: List<VectorFeature>) {

  private val index = FeatureIndex.build(features.filter { it.affectsHeight })
  private val tiles = HashMap<Pair<Int, Int>, FeatureEvaluator>()

  /** [FeatureEvaluator.heightAt], asking only the features near ([x], [y]). */
  fun heightAt(x: Double, y: Double, baseHeight: Double): Double {
    val column = floor(x / TILE_METRES).toInt()
    val row = floor(y / TILE_METRES).toInt()

    return tiles.getOrPut(column to row) { evaluatorOf(column, row) }.heightAt(x, y, baseHeight)
  }

  private fun evaluatorOf(column: Int, row: Int): FeatureEvaluator {
    val minX = column * TILE_METRES
    val minY = row * TILE_METRES

    return FeatureEvaluator(index.query(Aabb(minX, minY, minX + TILE_METRES, minY + TILE_METRES)))
  }

  private companion object {
    /** Small against a river's bounds, and still dozens of the coast's samples to a tile. */
    const val TILE_METRES = 1_000.0
  }
}
