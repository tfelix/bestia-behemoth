package net.bestia.zone.battle

import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.cluster.ghost.BorderResidents
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** What can be hurt or healed is what the entities of a neighbour node have to see. */
@Component
class BattleBorderResidents : BorderResidents {

  override fun each(world: World, found: (id: EntityId, at: Vec3L) -> Unit) {
    world.query(Position::class, Health::class).each { id -> found(id, get<Position>().toVec3L()) }
  }
}
