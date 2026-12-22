package net.bestia.zone.cartography.render

import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.fields.Noise

/**
 * Where the map reads land cover for a point: a little way off it, so the edge of a wood or a marsh wanders
 * instead of tracing the kilometre cells its raster is stored on.
 *
 * Shared by the ground's colour and the symbols on it, so both change along the same line. Seeded from the world
 * alone: the edge has to stay where it is at every zoom.
 */
internal object CoverWarp {

  /** @return the warped position, in metres */
  fun at(worldSeed: Long, worldX: Double, worldY: Double): DoubleArray {
    val warped = Noise.warp(
      GenRng.hash(worldSeed, SALT),
      worldX / WAVELENGTH, worldY / WAVELENGTH,
      AMPLITUDE / WAVELENGTH, octaves = OCTAVES
    )
    warped[0] *= WAVELENGTH
    warped[1] *= WAVELENGTH
    return warped
  }

  /** Under the 1 km raster cell, so every cell edge gets bent within itself. */
  private const val WAVELENGTH = 800.0

  /**
   * Not how far the lookup moves: [Noise.warp] scales fbm, whose median is near a quarter, so the median lookup
   * moves about 170 m. Large enough that the warp folds at a wood's edge, which draws as outlying stands.
   */
  private const val AMPLITUDE = 700.0

  /** Three, so the bent edge has a wobble on it and not one smooth swing per cell. */
  const val OCTAVES = 3

  private const val SALT = 7L
}
