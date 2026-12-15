package net.bestia.zone.townsfolk.perception

import net.bestia.zone.geometry.Vec3L

/** Where a settlement gathers for a feast. Behind an interface for [SettlementGathering]'s reason. */
fun interface SettlementFeasts {

  /** Where [settlement] celebrates on absolute Bestia [day], or null on an ordinary day. */
  fun feastSpot(settlement: Int, day: Long): Vec3L?

  companion object {
    val NONE = SettlementFeasts { _, _ -> null }
  }
}
