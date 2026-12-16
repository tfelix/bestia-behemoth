package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * One kind of thing that a node leaves on a ghost and that is meant for the entity itself: gained experience,
 * a heal. [GhostDues] carries it to the node that simulates the entity. The component that holds it must be
 * `@NotMirrored`, or it would come back with the next image and be carried again.
 */
interface OwedToOwner {

  /** Names the kind on the wire. Never reused. */
  val kind: Int

  /**
   * Takes everything of this kind off the ghosts of this world.
   *
   * @param owed called per ghost with what was taken
   */
  fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit)

  /** Gives what [take] took on another node to the entity, which lives here. */
  fun give(world: World, entityId: EntityId, payload: ByteArray)
}
