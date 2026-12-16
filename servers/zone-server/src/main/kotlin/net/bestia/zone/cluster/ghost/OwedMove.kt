package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ForcedMovement
import net.bestia.zone.movement.MoveDue
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Pushes, pulls and blinks that this node gave to an entity of another node. Only that node may move it. */
@Component
class OwedMove(
  private val forcedMovement: ForcedMovement,
) : OwedToOwner {

  override val kind = 5

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(MoveDue::class).forEach { owed(it.entityId, it.ownerNodeId, encode(it.due)) }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    val move = decode(payload)

    if (move.isBlink) {
      forcedMovement.blinkTo(world, entityId, move.to)
    } else {
      forcedMovement.towards(world, entityId, move.to, move.maxTiles, move.keepDistance)
    }
  }

  companion object {
    private const val BYTES = 3 * Long.SIZE_BYTES + 2 * Int.SIZE_BYTES + 1

    fun encode(move: MoveDue): ByteArray {
      return ByteBuffer.allocate(BYTES)
        .putLong(move.to.x).putLong(move.to.y).putLong(move.to.z)
        .putInt(move.maxTiles).putInt(move.keepDistance)
        .put(if (move.isBlink) 1 else 0)
        .array()
    }

    fun decode(payload: ByteArray): MoveDue {
      val buffer = ByteBuffer.wrap(payload)

      return MoveDue(
        to = Vec3L(buffer.long, buffer.long, buffer.long),
        maxTiles = buffer.int,
        keepDistance = buffer.int,
        isBlink = buffer.get().toInt() == 1,
      )
    }
  }
}
