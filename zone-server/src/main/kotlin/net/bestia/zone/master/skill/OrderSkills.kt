package net.bestia.zone.master.skill

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** The skills a master holds by its Order, by id and level. A port: the faction slice sits above this one. */
fun interface OrderSkills {

  fun of(world: World, master: EntityId): Map<Long, Int>
}
