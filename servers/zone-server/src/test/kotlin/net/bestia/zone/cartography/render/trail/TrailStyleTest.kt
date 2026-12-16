package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.Viewport
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.cartography.render.trail.TrailScene.WayKind
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.assertTrue

/**
 * Renders [SampleTrailScene] - 20 x 20 km at 20 m per pixel - and checks the trail map's acceptance criteria.
 *
 * The picture lands in `build/trail-map/sample.png`; that file is the point of the spike, the checks only keep
 * the criteria from silently regressing while the look is iterated on. Run on its own:
 * `./gradlew :zone-server:test --tests '*TrailStyleTest'`.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrailStyleTest {

  private val view = Viewport(0.0, 0.0, METRES_PER_PIXEL, SIZE, SIZE)
  private val scene = SampleTrailScene.scene
  private val fields by lazy { TrailFields.sample(view, scene) }

  private val image: BufferedImage by lazy {
    val started = System.nanoTime()
    val rendered = TrailStyle().render(view, scene)
    println("trail map rendered in ${(System.nanoTime() - started) / 1_000_000} ms")

    // The legend goes beside the map on a sheet of its own, so it hides nothing and the checks judge the map alone.
    val sheet = BufferedImage(SIZE + LEGEND_COLUMN, SIZE, BufferedImage.TYPE_INT_RGB)
    val g = sheet.createGraphics()
    g.color = Color.WHITE
    g.fillRect(0, 0, sheet.width, sheet.height)
    g.drawImage(rendered, 0, 0, null)
    TrailLegend.draw(g, sheet.width - 12.0, 12.0)
    g.dispose()

    val out = File("build/trail-map/sample.png")
    out.parentFile.mkdirs()
    ImageIO.write(sheet, "png", out)
    println("trail map written to ${out.absolutePath}")
    rendered
  }

  @Test
  fun `snowfields are white`() {
    val snow = pixels { fields.isSnow(it) && !fields.isSea(it) }
    val white = snow.count { brightness(it) > 0.86 && saturation(it) < 0.12 }

    assertTrue(snow.size > 500, "the sample has too little snow to judge: ${snow.size} px")
    // Shadowed slopes and contour lines darken some of it; most must still read as white.
    assertTrue(white > snow.size * 0.6, "only $white of ${snow.size} snow pixels are white")
  }

  @Test
  fun `high ground is browner and greyer than the lowland`() {
    val open = { i: Int -> !fields.isSnow(i) && !fields.isForest(i) && !fields.isSwamp(i) && !fields.isSea(i) }
    val lowland = pixels { open(it) && fields.elevation[it] in 60f..400f }
    val highland = pixels { open(it) && fields.elevation[it] in 2250f..2600f }

    val low = average(lowland)
    val high = average(highland)
    assertTrue(brightness(high) < brightness(low), "high ground is not darker: ${hex(high)} vs ${hex(low)}")
    // Greyer as in less colourful: the lowland tint is pale, so chroma separates them where saturation does not.
    assertTrue(chroma(high) < chroma(low), "high ground is not greyer: ${hex(high)} vs ${hex(low)}")
    assertTrue(high.red > high.blue && high.red >= high.green, "high ground is not brownish: ${hex(high)}")
  }

  @Test
  fun `forests are green areas with tree pictograms and no specks`() {
    val forest = pixels { fields.isForest(it) && !fields.isSnow(it) }
    val green = average(forest)
    assertTrue(green.green > green.red && green.green > green.blue, "forest is not green: ${hex(green)}")

    val inked = forest.count { brightness(it) < 0.25 }
    assertTrue(inked > forest.size * 0.02, "forest carries almost no tree symbols: $inked of ${forest.size}")

    val smallest = smallestPatch(fields.forest)
    val minPixels = 250_000.0 / (METRES_PER_PIXEL * METRES_PER_PIXEL)
    assertTrue(smallest >= minPixels * 0.9, "a forest speck of $smallest px survived")
  }

  @Test
  fun `land cover stops at the coast`() {
    val spilled = (0 until SIZE * SIZE).count {
      fields.isSea(it) && (fields.forest[it] >= 0.5f || fields.swamp[it] >= 0.5f || fields.sand[it] >= 0.5f)
    }
    assertTrue(spilled == 0, "$spilled sea pixels carry forest, swamp or sand")
    assertTrue((0 until SIZE * SIZE).count { fields.isSand(it) } > 500, "the sample has no beach to see")
  }

  @Test
  fun `ways cross rivers on bridges`() {
    val crossings = BridgeInk.crossings(view, scene, fields)
    val kinds = crossings.map { it.kind }.toSet()
    assertTrue(WayKind.MAJOR_ROAD in kinds, "expected a road bridge, found $kinds")
    // The Erlenbach is a brook at this scale: footpaths ford it.
    assertTrue(WayKind.TRAIL !in kinds, "expected footpaths to ford the brook, found $kinds")

    // Each bridge shows dark parapets on both sides of the way, where the river would otherwise be blue.
    for (c in crossings) {
      val offset = WayInk.outerWidth(c.kind) / 2 + 1.3
      val parapets = listOf(-1.0, 1.0).map { side ->
        val x = (c.x - sin(c.heading) * offset * side).roundToInt()
        val y = (c.y + cos(c.heading) * offset * side).roundToInt()
        (-1..1).flatMap { dx -> (-1..1).map { dy -> brightness(image.getRGB((x + dx).coerceIn(0, SIZE - 1), (y + dy).coerceIn(0, SIZE - 1))) } }.min()
      }
      assertTrue(parapets.all { it < 0.5 }, "the ${c.kind} bridge at ${c.x.toInt()},${c.y.toInt()} has no parapets: $parapets")
    }
  }

  @Test
  fun `a major road is a band between two dark lines`() {
    // Across the coast road, well west of the city.
    val road = scene.ways.first { it.kind == WayKind.MAJOR_ROAD }
    val at = road.points.minBy { hypot(it.x + 7000.0, 0.0) }
    val sx = view.screenX(at.x).toInt()
    val sy = view.screenY(at.y).toInt()

    val column = (sy - 6..sy + 6).map { image.getRGB(sx, it) }
    val dark = column.indices.filter { brightness(column[it]) < 0.45 }
    val bright = column.indices.filter { saturation(column[it]) > 0.45 && brightness(column[it]) > 0.75 }

    assertTrue(bright.isNotEmpty(), "no fill in the road band: ${column.map { hex(Color(it)) }}")
    assertTrue(dark.any { it < bright.min() } && dark.any { it > bright.max() }, "the band is not cased on both sides: ${column.map { hex(Color(it)) }}")
  }

  @Test
  fun `minor roads and trails are single dashed lines`() {
    for (kind in listOf(WayKind.MINOR_ROAD, WayKind.TRAIL)) {
      val colour = if (kind == WayKind.TRAIL) TrailPalette.trail else TrailPalette.minorRoad
      val way = scene.ways.filter { it.kind == kind }.maxBy { length(it.points) }
      val share = inkedShare(way.points, colour)
      assertTrue(share in 0.3..0.85, "$kind is not dashed: ${"%.2f".format(share)} of its length is inked")
    }
  }

  private fun length(points: List<Vec2d>): Double {
    return (1 until points.size).sumOf { hypot(points[it].x - points[it - 1].x, points[it].y - points[it - 1].y) }
  }

  /** Share of a way's length drawn in its colour, sampled once per pixel travelled however short its segments. */
  private fun inkedShare(points: List<Vec2d>, colour: Color): Double {
    var inked = 0
    var total = 0
    var carried = 0.0
    for (k in 0 until points.size - 1) {
      val ax = view.screenX(points[k].x)
      val ay = view.screenY(points[k].y)
      val bx = view.screenX(points[k + 1].x)
      val by = view.screenY(points[k + 1].y)
      val segment = hypot(bx - ax, by - ay)
      var t = 1.0 - carried
      while (t <= segment) {
        val x = (ax + (bx - ax) * t / segment).toInt()
        val y = (ay + (by - ay) * t / segment).toInt()
        t += 1.0
        if (x !in 0 until SIZE || y !in 0 until SIZE) continue
        total++
        // Loose, because antialiasing pales a thin diagonal line well away from its ink colour.
        if (distance(Color(image.getRGB(x, y)), colour) < 100.0) inked++
      }
      carried = segment - (t - 1.0)
    }
    return inked.toDouble() / total
  }

  /** Size in pixels of the smallest 4-connected patch at or above one half. */
  private fun smallestPatch(field: FloatArray): Int {
    val seen = BooleanArray(field.size)
    var smallest = Int.MAX_VALUE
    for (start in field.indices) {
      if (seen[start] || field[start] < 0.5f) continue
      val stack = ArrayDeque<Int>()
      stack.add(start)
      seen[start] = true
      var count = 0
      while (stack.isNotEmpty()) {
        val i = stack.removeLast()
        count++
        val x = i % SIZE
        val y = i / SIZE
        for ((nx, ny) in listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1)) {
          if (nx !in 0 until SIZE || ny !in 0 until SIZE) continue
          val n = ny * SIZE + nx
          if (!seen[n] && field[n] >= 0.5f) {
            seen[n] = true
            stack.add(n)
          }
        }
      }
      smallest = minOf(smallest, count)
    }
    return smallest
  }

  private fun pixels(where: (Int) -> Boolean): List<Int> {
    return (0 until SIZE * SIZE).filter(where).map { image.getRGB(it % SIZE, it / SIZE) }
  }

  private fun average(rgbs: List<Int>): Color {
    val c = rgbs.map { Color(it) }
    return Color(c.sumOf { it.red } / c.size, c.sumOf { it.green } / c.size, c.sumOf { it.blue } / c.size)
  }

  private fun brightness(rgb: Int): Double {
    return brightness(Color(rgb))
  }

  private fun brightness(c: Color): Double {
    return Color.RGBtoHSB(c.red, c.green, c.blue, null)[2].toDouble()
  }

  private fun saturation(rgb: Int): Double {
    return saturation(Color(rgb))
  }

  private fun saturation(c: Color): Double {
    return Color.RGBtoHSB(c.red, c.green, c.blue, null)[1].toDouble()
  }

  private fun chroma(c: Color): Int {
    return maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
  }

  private fun distance(a: Color, b: Color): Double {
    return Math.sqrt(((a.red - b.red) * (a.red - b.red) + (a.green - b.green) * (a.green - b.green) + (a.blue - b.blue) * (a.blue - b.blue)).toDouble())
  }

  private fun hex(c: Color): String {
    return "#%02x%02x%02x".format(c.red, c.green, c.blue)
  }

  private companion object {
    const val SIZE = 1000
    const val METRES_PER_PIXEL = 20.0
    const val LEGEND_COLUMN = 224
  }
}
