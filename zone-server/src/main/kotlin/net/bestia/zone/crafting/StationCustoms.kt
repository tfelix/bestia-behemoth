package net.bestia.zone.crafting

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** What a town makes of somebody working a craft station in it, see `pantheon.ForgeCustom`. */
fun interface StationCustoms {

  fun stationWorked(world: World, masterEntityId: EntityId, at: Vec3L)

  companion object {
    val NONE = StationCustoms { _, _, _ -> }
  }
}
