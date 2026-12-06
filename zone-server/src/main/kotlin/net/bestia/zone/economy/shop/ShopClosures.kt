package net.bestia.zone.economy.shop

import net.bestia.zone.world.time.BestiaDateTime

/** Shuts a counter inside its hours, for something the town is doing rather than the merchant. */
fun interface ShopClosures {

  fun isShut(counter: Counter, now: BestiaDateTime): Boolean

  companion object {
    val NONE = ShopClosures { _, _ -> false }
  }
}
