package net.bestia.worldgen.civ

import net.bestia.worldgen.vector.Vec2d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Which sides of a settlement its fields lie on.
 *
 * Not all round it. A village ploughs where the ground is most level, dry and open, and leaves the wood and
 * the hillside alone, so its fields lie to one side or two. The best side it has, not a side that passes a
 * test: in hill country and in the forest people ploughed too. A ring of fields at an even distance is the
 * shape of a rule, not of a place.
 */
internal class FieldSides private constructor(
  private val centre: Vec2d,
  private val edge: Double,
  private val towards: List<Vec2d>,
  /** What the best side is worth on the whole, from 0 to 1. */
  val worth: Double
) {

  val none: Boolean = towards.isEmpty()

  /**
   * How far out [at] lies, for the order in which ground is taken: lowest first.
   *
   * Measured from the town's edge on a chosen side, and counted short sideways. So the fields spread along
   * that edge before they go deep, and the far side of the town comes last.
   */
  fun farness(at: Vec2d): Double {
    return towards.minOf { side ->
      val from = at - (centre + side * edge)
      val out = from dot side
      val sideways = (from dot side.perpendicular()) / SPREAD
      sqrt(out * out + sideways * sideways)
    }
  }

  companion object {

    /**
     * @param worth how good a point is for a field, from 0 to 1: level, dry and clear of trees.
     */
    fun of(frame: TownFrame, reach: Double, worth: (Vec2d) -> Double, key: Long, roll: (Long, Long) -> Double): FieldSides {
      val worths = (0 until BEARINGS).map { worthOf(frame, reach, it, worth) }
      // The roll only settles a tie, so two equally good sides do not always resolve to the east.
      val scores = worths.indices.map { worths[it] + roll(key + it, TIE_SALT) * TIE }
      val best = scores.indices.maxBy { scores[it] }
      if (worths[best] < LEAST_WORTH) return FieldSides(frame.centre, frame.builtRadius, emptyList(), 0.0)

      val towards = arrayListOf(unit(best))
      // A second side only where it is about as good and really another side.
      val second = scores.indices
        .filter { apart(it, best) >= BEARINGS / 4 && scores[it] >= scores[best] * SECOND_BEST }
        .maxByOrNull { scores[it] }
      if (second != null && roll(key, SECOND_SALT) < SECOND_SHARE) towards.add(unit(second))

      return FieldSides(frame.centre, frame.builtRadius, towards, worths[best])
    }

    private fun worthOf(frame: TownFrame, reach: Double, bearing: Int, worth: (Vec2d) -> Double): Double {
      var sum = 0.0
      for (ring in 1..RINGS) {
        val away = frame.builtRadius + (reach - frame.builtRadius) * ring / (RINGS + 1.0)
        for (fan in -1..1) {
          val angle = (bearing + fan * FAN) * 2.0 * PI / BEARINGS
          sum += worth(frame.centre + Vec2d(cos(angle), sin(angle)) * away)
        }
      }
      return sum / (RINGS * 3)
    }

    private fun unit(bearing: Int): Vec2d {
      val angle = bearing * 2.0 * PI / BEARINGS
      return Vec2d(cos(angle), sin(angle))
    }

    private fun apart(a: Int, b: Int): Int {
      val steps = abs(a - b)
      return minOf(steps, BEARINGS - steps)
    }

    private const val BEARINGS = 12

    /** Rings of sample points out from the built edge, and how far either side of a bearing they fan, in bearings. */
    private const val RINGS = 4
    private const val FAN = 0.4

    /** How much further sideways than outwards the fields spread. */
    private const val SPREAD = 1.7

    /** What a side must be worth for anybody to plough it at all. */
    private const val LEAST_WORTH = 0.06

    private const val TIE = 0.04
    private const val SECOND_BEST = 0.85
    private const val SECOND_SHARE = 0.5

    private const val TIE_SALT = 0x79L
    private const val SECOND_SALT = 0x7AL
  }
}
