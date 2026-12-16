package net.bestia.zone.battle

import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.cluster.ghost.GhostFeed
import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Status effects that entities of this node put on or took off an entity of another node. That node applies
 * them, so the effect's script, its duration and its end run where the entity is simulated.
 */
@Component
class OwedStatus(
  @Lazy private val statusEffects: StatusEffectService,
  private val feed: GhostFeed,
) : OwedToOwner {

  override val kind = 3

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(StatusDue::class).forEach {
      // The effect names who gave it, and its script may ask about that entity.
      sourceOf(it.due)?.let { source -> feed.showNow(world, it.ownerNodeId, source) }
      owed(it.entityId, it.ownerNodeId, encode(it.due))
    }
  }

  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    when (val due = decode(payload)) {
      is StatusDue.Apply -> statusEffects.applyEffect(
        world, entityId, due.definitionId, due.level, due.sourceEntityId, due.durationSeconds, due.amount, due.potency,
        due.pricePaid,
      )

      is StatusDue.Remove -> {
        if (due.from == null) {
          statusEffects.removeEffect(world, entityId, due.definitionId, due.reason)
        } else {
          statusEffects.removeEffectFrom(world, entityId, due.definitionId, due.from, due.reason)
        }
      }
    }
  }

  private fun sourceOf(due: StatusDue): EntityId? {
    return when (due) {
      is StatusDue.Apply -> due.sourceEntityId
      is StatusDue.Remove -> due.from
    }
  }

  companion object {
    private const val APPLY = 0
    private const val REMOVE = 1
    private const val NOBODY = 0L

    fun encode(due: StatusDue): ByteArray {
      val bytes = ByteArrayOutputStream()
      val out = DataOutputStream(bytes)
      when (due) {
        is StatusDue.Apply -> {
          out.writeByte(APPLY)
          out.writeLong(due.definitionId)
          out.writeInt(due.level)
          out.writeLong(due.sourceEntityId ?: NOBODY)
          out.writeDouble(due.durationSeconds ?: Double.NaN)
          out.writeInt(due.amount)
          out.writeInt(due.potency)
          out.writeBoolean(due.pricePaid)
        }

        is StatusDue.Remove -> {
          out.writeByte(REMOVE)
          out.writeLong(due.definitionId)
          out.writeByte(due.reason.ordinal)
          out.writeLong(due.from ?: NOBODY)
        }
      }

      return bytes.toByteArray()
    }

    fun decode(payload: ByteArray): StatusDue {
      val input = DataInputStream(ByteArrayInputStream(payload))

      return when (input.readByte().toInt()) {
        APPLY -> StatusDue.Apply(
          definitionId = input.readLong(),
          level = input.readInt(),
          sourceEntityId = input.readLong().takeIf { it != NOBODY },
          durationSeconds = input.readDouble().takeIf { !it.isNaN() },
          amount = input.readInt(),
          potency = input.readInt(),
          pricePaid = input.readBoolean(),
        )

        else -> StatusDue.Remove(
          definitionId = input.readLong(),
          reason = RemovalReason.entries[input.readByte().toInt()],
          from = input.readLong().takeIf { it != NOBODY },
        )
      }
    }
  }
}
