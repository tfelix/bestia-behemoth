package net.bestia.zone.world.mana

import net.bestia.zone.ecs.core.World

/** Hears cells settle into a new tier. Called on the tick but inside no system, one minute's changes at once. */
fun interface ManaTierListener {

  fun onTiersChanged(world: World, changes: List<ManaTiers.Change>)
}
