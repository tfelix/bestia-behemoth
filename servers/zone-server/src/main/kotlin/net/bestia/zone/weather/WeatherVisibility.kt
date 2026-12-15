package net.bestia.zone.weather

import net.bestia.worldgen.climate.WeatherKind
import net.bestia.worldgen.climate.WeatherState

/**
 * How far one sees in a weather, and how much of its sight a creature keeps there.
 *
 * The visibility per kind is the client's `WeatherLook` table, so a creature loses sight where the player's view
 * fogs over. Change both together.
 */
object WeatherVisibility {

  /** The share of its sight a creature keeps in the thickest weather. */
  const val SIGHT_FLOOR = 0.35

  /** `1` on a clear day down to near zero in a whiteout. */
  fun of(state: WeatherState): Double {
    val clear = 1.0
    val hard = state.intensity.coerceIn(0.0, 1.0)

    return when (state.kind) {
      WeatherKind.CLEAR -> clear
      WeatherKind.CLOUDY -> clear
      WeatherKind.FOG -> lerp(0.45, 0.07, hard)
      WeatherKind.RAIN -> lerp(0.9, 0.6, hard)
      WeatherKind.HEAVY_RAIN -> lerp(0.7, 0.4, hard)
      WeatherKind.THUNDERSTORM -> lerp(0.6, 0.35, hard)
      WeatherKind.SNOW -> lerp(0.8, 0.5, hard)
      WeatherKind.BLIZZARD -> lerp(0.35, 0.08, hard)
      WeatherKind.SANDSTORM -> lerp(0.4, 0.1, hard)
      WeatherKind.MANA_STORM -> lerp(0.85, 0.55, hard)
      WeatherKind.TORNADO -> lerp(0.5, 0.25, hard)
    }
  }

  /** Mob sight is a few metres where the player's view is tens, so it may not shrink by the full visibility. */
  fun sightShareOf(state: WeatherState): Double {
    return SIGHT_FLOOR + (1.0 - SIGHT_FLOOR) * of(state)
  }

  private fun lerp(from: Double, to: Double, t: Double): Double {
    return from + (to - from) * t
  }
}
