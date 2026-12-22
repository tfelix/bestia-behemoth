package net.bestia.zone.ai.ecs

import net.bestia.zone.ecs.core.Component

/**
 * On a creature that gives up a fight which leads it more than [tiles] from its home. See [LeashSystem].
 *
 * @property breakingOffFor seconds since it gave up, null while it does not
 */
data class Leash(val tiles: Long = BOSS_TILES, var breakingOffFor: Float? = null) : Component {

  companion object {
    /** Well past any skill's reach, so nobody stands outside it and shoots. */
    const val BOSS_TILES = 150L
  }
}
