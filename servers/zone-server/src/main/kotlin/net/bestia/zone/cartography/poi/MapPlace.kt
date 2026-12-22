package net.bestia.zone.cartography.poi

import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.poi.PoiKind
import net.bestia.worldgen.vector.FeatureKind

/**
 * A place of the world a map may show, in world metres: a settlement, a ruin, a waystone.
 *
 * [name] is generated for this one place and only exists in English. A place without one is called after its [kind]
 * or [poi], which are closed lists the client can translate.
 */
data class MapPlace(
  val id: Long,
  val kind: FeatureKind,
  val x: Double,
  val y: Double,
  val name: String?,
  /** Null for anything but a settlement. */
  val tier: SettlementTier?,
  val poi: PoiKind?,
)
