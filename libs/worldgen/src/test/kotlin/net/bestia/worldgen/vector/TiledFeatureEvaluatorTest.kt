package net.bestia.worldgen.vector

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TiledFeatureEvaluatorTest {

  private val random = Random(7)

  /** Ridges and roads up to three tiles long, so many cross a tile border and many lie on top of each other. */
  private val features = (1L..200L).map { id ->
    val from = randomPoint()
    val to = Vec2d(from.x + random.nextDouble(-3_000.0, 3_000.0), from.y + random.nextDouble(-3_000.0, 3_000.0))
    val line = Polyline(listOf(from, to))

    if (id % 2 == 0L) ridge(id, line) else road(id, line)
  }

  @Test
  fun `every height is the plain evaluator's, to the last bit`() {
    val plain = FeatureEvaluator(features)
    val tiled = TiledFeatureEvaluator(features)
    val points = List(20_000) { randomPoint() }

    val heights = points.map { plain.heightAt(it.x, it.y, GROUND) }

    assertTrue(heights.count { it != GROUND } > 1_000, "too few points lie on a feature to compare anything")
    assertEquals(heights, points.map { tiled.heightAt(it.x, it.y, GROUND) })
  }

  /** On both sides of zero, where a tile index that rounds towards zero would be wrong. */
  private fun randomPoint() = Vec2d(random.nextDouble(-5_000.0, 5_000.0), random.nextDouble(-5_000.0, 5_000.0))

  private fun road(id: Long, line: Polyline) = LinearFeatures.road(
    id = FeatureId(id),
    centerline = line,
    surfaceElevation = { 90.0 },
    halfWidth = { 20.0 },
    shoulder = { 30.0 }
  )

  private fun ridge(id: Long, line: Polyline) = LinearFeatures.moraine(
    id = FeatureId(id),
    centerline = line,
    halfWidth = { 60.0 },
    ridgeHeight = { 25.0 }
  )

  private companion object {
    const val GROUND = 100.0
  }
}
