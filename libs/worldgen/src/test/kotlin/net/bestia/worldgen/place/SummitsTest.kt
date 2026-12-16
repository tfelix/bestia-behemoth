package net.bestia.worldgen.place

import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.StandardWorld
import net.bestia.worldgen.pipeline.TestWorlds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class SummitsTest {

  private val world by lazy {
    TestWorlds.get(
      WorldConfig(seed = StandardWorld.DEFAULT_SEED, widthCells = 128, heightCells = 128)
    )
  }

  private val summits by lazy { Summits.of(world.world, world.base) }

  @Test
  fun `the world has named peaks and hills`() {
    val byKind = summits.all.groupingBy { it.kind }.eachCount()
    println("Summits: $byKind")
    println(summits.all.sortedByDescending { it.height }.take(12).joinToString("\n") {
      "  ${it.name.padEnd(24)} ${it.kind} ${it.height.toInt()} m, relief ${it.relief.toInt()} m"
    })

    assertTrue((byKind[SummitKind.PEAK] ?: 0) > 0) { "no peaks in a world with mountains: $byKind" }
    assertTrue((byKind[SummitKind.HILL] ?: 0) > 0) { "no hills: $byKind" }
    assertTrue(summits.all.all { it.name.isNotBlank() }) { "a summit has no name" }
  }

  @Test
  fun `some names remember local history`() {
    val remembered = summits.all.filter { it.namedForSite >= 0 || it.namedForSettlement >= 0 }
    println(remembered.take(10).joinToString("\n") { "  ${it.name}" })

    assertTrue(remembered.isNotEmpty()) { "no summit is named for anything that happened near it" }
    for (summit in remembered.filter { it.namedForFigure >= 0 }) {
      val figure = world.world.chronicle.figures[summit.namedForFigure]
      assertEquals(world.world.chronicle.sites[summit.namedForSite].figure, figure.index) {
        "${summit.name} names a figure who is not buried at the site it names"
      }
    }
  }

  @Test
  fun `a summit stands on its own top`() {
    // The raster's highest cell is only near a top; the label must sit on it, not beside it.
    for (summit in summits.all) {
      val top = world.base.heightAt(summit.position.x, summit.position.y)
      for (k in 0 until 8) {
        val angle = 2 * PI * k / 8
        val around = world.base.heightAt(summit.position.x + cos(angle) * 150, summit.position.y + sin(angle) * 150)
        assertTrue(around <= top + 2.0) { "${summit.name} at ${summit.position} is $top m with $around m 150 m away" }
      }
    }
  }

  @Test
  fun `neighbouring summits do not share a name`() {
    for ((i, a) in summits.all.withIndex()) {
      for (b in summits.all.drop(i + 1)) {
        if (a.position.distanceTo(b.position) < 20_000.0) {
          assertTrue(a.name != b.name) { "two summits named ${a.name} stand ${a.position.distanceTo(b.position).toInt()} m apart" }
        }
      }
    }
  }

  @Test
  fun `the same world names the same summits`() {
    val again = Summits.of(world.world, world.base)
    assertEquals(summits.all.map { it.name }, again.all.map { it.name })
  }
}
