package net.bestia.zone.structure

import net.bestia.zone.geometry.Vec3L

/** Whether a roof or rock covers a spot closely enough to keep the weather off. See [RoofQuery]. */
fun interface Roofs {

  fun isRoofedAt(at: Vec3L): Boolean

  companion object {
    /** A cover higher above the ground than this lets the storm in from the side. */
    const val REACH_METRES = 4.0
  }
}
