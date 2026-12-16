package net.bestia.zone.cartography.render.trail

import net.bestia.worldgen.render.GradientRamp
import java.awt.Color

/** The trail map's colours: a pale hypsometric ground under strong, few-coloured ink. */
internal object TrailPalette {

  /**
   * Ground tint by metres above sea: pale green lowland, straw, tan, then brownish grey towards the summits.
   * Kept pale so contours, forest and roads stay the loudest things on the map.
   */
  const val TINT_TOP_METRES = 3200.0
  val tint: GradientRamp = GradientRamp.of(
    0.0 / TINT_TOP_METRES to 0xdde8c4,
    250.0 / TINT_TOP_METRES to 0xe6ebc6,
    700.0 / TINT_TOP_METRES to 0xefe8c2,
    1200.0 / TINT_TOP_METRES to 0xebdbb2,
    1700.0 / TINT_TOP_METRES to 0xdbc39f,
    2150.0 / TINT_TOP_METRES to 0xc3ad94,
    2550.0 / TINT_TOP_METRES to 0xab9e93,
    3200.0 / TINT_TOP_METRES to 0x9e9893,
  )

  /** Steep ground high up is bare rock whatever its height says. */
  const val ROCK = 0x958b82
  const val SNOW = 0xfbfcfd
  const val SNOW_SHADOW = 0x9fb4cc
  const val FOREST = 0xb6d49a
  const val SWAMP = 0xd2e6d6

  /** Muted like [FOREST], so a beach reads as cover rather than as a highlighted zone. */
  const val SAND = 0xf1e3a6
  const val SEA = 0xb4dbf0
  const val SEA_DEEP = 0x8fc5e6
  const val LAKE = 0xa3d2ef
  const val SHADOW = 0x4a4f63
  const val LIGHT = 0xffffff

  val waterInk = Color(0x2f7fbf)
  val contour = Color(0xa8764c)
  val contourOnSnow = Color(0x6d9cc6)
  val forestEdge = Color(0x5f8f4a)
  val treeInk = Color(0x1c2418)
  val swampInk = Color(0x3d7fa8)
  val roadCasing = Color(0x3b332d)
  val majorRoadFill = Color(0xf6c94f)
  val streetFill = Color(0xffffff)
  val minorRoad = Color(0x2e2925)
  val trail = Color(0xc8372d)
  val builtUp = Color(0xe9d6c3)
  val building = Color(0x8a4a2e)
  val ink = Color(0x1e1e1e)
  val hut = Color(0xc8372d)
  val halo = Color(255, 255, 255, 210)
}
