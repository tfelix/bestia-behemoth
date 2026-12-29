package net.bestia.loadtest.play

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class WalkTest {

  private val start = Tiles.at(10, 10, 0)
  private val tiles = listOf(Tiles.at(11, 10, 0), Tiles.at(12, 11, 0), Tiles.at(13, 11, 0))

  @Test
  fun `a walk that just began stands on its start and steps onto the first tile`() {
    val walk = walkingFor(millis = 0)

    assertEquals(start, walk.tileNow())
    assertEquals(tiles.first(), walk.nextTile())
  }

  @Test
  fun `a diagonal step takes longer than a straight one`() {
    // 1 m straight and 1.41 m across at 1 m per second: the second tile is reached after 2.41 s.
    assertEquals(tiles[0], walkingFor(millis = 2_200).tileNow())
    assertEquals(tiles[1], walkingFor(millis = 2_600).tileNow())
  }

  @Test
  fun `a walk past its end stays on the last tile`() {
    val walk = walkingFor(millis = 60_000)

    assertEquals(tiles.last(), walk.tileNow())
    assertEquals(tiles.last(), walk.nextTile())
  }

  private fun walkingFor(millis: Long): Walk {
    return Walk(start, tiles, metresPerSecond = 1f, beganAtNanos = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(millis))
  }
}
