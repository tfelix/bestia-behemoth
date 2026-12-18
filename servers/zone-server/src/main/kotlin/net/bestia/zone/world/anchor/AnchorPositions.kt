package net.bestia.zone.world.anchor

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position

/** Where the world is simulated as if a player stood there: what dens and wildlife wake around. */
object AnchorPositions {

  fun of(world: World): List<Vec3L> =
    world.query(Position::class, SimulationAnchor::class).map { get<Position>().toVec3L() }

  /** With the players of other nodes that stand near this node's ground. */
  fun of(world: World, distant: DistantAnchors): List<Vec3L> {
    val here = of(world)

    return if (distant.positions().isEmpty()) here else here + distant.positions()
  }
}
