package net.bestia.zone.weather

/** The air temperatures, in degrees Celsius, a body bears without losing stamina. */
data class ComfortWindow(
  val lowCelsius: Double,
  val highCelsius: Double,
) {

  fun widenedBy(coldCelsius: Double, heatCelsius: Double): ComfortWindow {
    return ComfortWindow(lowCelsius - coldCelsius, highCelsius + heatCelsius)
  }

  /** Degrees outside the window, zero inside it. */
  fun excessOf(airCelsius: Double): Double {
    return when {
      airCelsius < lowCelsius -> lowCelsius - airCelsius
      airCelsius > highCelsius -> airCelsius - highCelsius
      else -> 0.0
    }
  }
}
