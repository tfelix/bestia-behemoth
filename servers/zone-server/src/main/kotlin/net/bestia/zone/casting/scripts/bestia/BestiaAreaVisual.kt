package net.bestia.zone.casting.scripts.bestia

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.status.StatusEffectId

/** What the client draws for an area a bestia skill leaves behind: ids from its `EffectVisual/DB`. */
object BestiaAreaVisual {

  const val SANCTUARY = 32L

  private const val EMBER_PATCH = 1L
  private const val QUAGMIRE = 11L
  private const val HURRICANE = 29L
  private const val ENDLESS_NIGHT = 30L
  private const val WIND_WARD = 31L

  /** A patch one tile around that hurts whoever stands in it. An element without its own burns like Ember. */
  fun patchOf(element: Element): Long {
    return when (element.base) {
      Element.WATER -> 21L
      Element.EARTH -> 22L
      Element.WIND -> 23L
      Element.POISON -> 24L
      Element.HOLY -> 25L
      Element.SHADOW -> 26L
      Element.GHOST -> 27L
      Element.UNDEAD -> 28L
      else -> EMBER_PATCH
    }
  }

  /** An area spell that lingers instead of bursting once. */
  fun stormOf(element: Element): Long {
    return when (element.base) {
      Element.WIND -> HURRICANE
      Element.SHADOW -> ENDLESS_NIGHT
      else -> patchOf(element)
    }
  }

  /** Ground that keeps [status] on whoever stands on it. */
  fun zoneOf(status: StatusEffectId?, element: Element): Long {
    return when (status) {
      StatusEffectId.QUAGMIRED -> QUAGMIRE
      StatusEffectId.SHELTERED -> WIND_WARD
      else -> patchOf(element)
    }
  }
}
