package net.bestia.zone.cartography.render.trail

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns a 0..1 density into an area with a clean border: averaged, then rid of specks and pinholes.
 *
 * Specks are judged by the area of the whole connected patch, not per pixel, so a narrow strip of wood
 * along a valley survives while a lone copse of the same density does not.
 *
 * Not yet tile-stable: a patch cut by the view edge is judged by the part in view. Fine for one frame;
 * a tiled map needs the area judged on a margin or upstream in the world.
 */
internal object AreaField {

  private const val REMOVED_INSIDE = 0.3f
  private const val FILLED_HOLE = 0.7f

  fun of(density: FloatArray, w: Int, h: Int, blurPixels: Double, minAreaPixels: Double, minHolePixels: Double): FloatArray {
    val radius = max(1, (blurPixels / 2.0).roundToInt())
    // Two box passes approximate a Gaussian closely enough that no blocky edge shows in the border.
    val field = boxBlur(boxBlur(density, w, h, radius), w, h, radius)

    dropSmallPatches(field, w, h, inside = true, minAreaPixels, replacement = REMOVED_INSIDE)
    dropSmallPatches(field, w, h, inside = false, minHolePixels, replacement = FILLED_HOLE)

    return field
  }

  private fun dropSmallPatches(field: FloatArray, w: Int, h: Int, inside: Boolean, minPixels: Double, replacement: Float) {
    val seen = BooleanArray(field.size)
    val stack = IntArray(field.size)
    val patch = IntArray(field.size)

    for (start in field.indices) {
      if (seen[start] || (field[start] >= 0.5f) != inside) continue

      var top = 0
      var count = 0
      var touchesEdge = false
      stack[top++] = start
      seen[start] = true

      while (top > 0) {
        val i = stack[--top]
        patch[count++] = i
        val x = i % w
        val y = i / w
        if (x == 0 || y == 0 || x == w - 1 || y == h - 1) touchesEdge = true

        for (n in intArrayOf(if (x > 0) i - 1 else -1, if (x < w - 1) i + 1 else -1, if (y > 0) i - w else -1, if (y < h - 1) i + w else -1)) {
          if (n >= 0 && !seen[n] && (field[n] >= 0.5f) == inside) {
            seen[n] = true
            stack[top++] = n
          }
        }
      }

      // Open ground running off the view is not a clearing, however little of it shows.
      val runsOffView = !inside && touchesEdge
      if (count < minPixels && !runsOffView) {
        for (k in 0 until count) patch[k].let { field[it] = replacement }
      }
    }
  }

  private fun boxBlur(source: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
    val across = FloatArray(source.size)
    for (y in 0 until h) {
      var sum = 0.0
      for (x in -radius..radius) sum += source[y * w + x.coerceIn(0, w - 1)]
      for (x in 0 until w) {
        across[y * w + x] = (sum / (2 * radius + 1)).toFloat()
        sum += source[y * w + (x + radius + 1).coerceAtMost(w - 1)] - source[y * w + (x - radius).coerceAtLeast(0)]
      }
    }

    val down = FloatArray(source.size)
    for (x in 0 until w) {
      var sum = 0.0
      for (y in -radius..radius) sum += across[y.coerceIn(0, h - 1) * w + x]
      for (y in 0 until h) {
        down[y * w + x] = (sum / (2 * radius + 1)).toFloat()
        sum += across[(y + radius + 1).coerceAtMost(h - 1) * w + x] - across[(y - radius).coerceAtLeast(0) * w + x]
      }
    }

    return down
  }
}
