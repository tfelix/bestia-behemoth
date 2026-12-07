package net.bestia.zone.heirloom

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** Who is out to bring a family's heirloom home. A port: the quests that send them sit above this slice. */
fun interface HeirloomSeekers {
  fun isSeeking(world: World, masterEntity: EntityId, heirloom: Heirloom): Boolean
}
