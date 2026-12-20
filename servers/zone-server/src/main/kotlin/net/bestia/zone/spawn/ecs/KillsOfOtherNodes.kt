package net.bestia.zone.spawn.ecs

import net.bestia.zone.cluster.ghost.OwedToOwner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.entity.observe.KillDue
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Tells a kill to the node of each master who earned it across the border. There the observers that count on
 * the master hear it, see [KillObserver.countsOnTheMaster]: a copy of a master holds no quest log to count in.
 */
@Component
class KillsOfOtherNodes(
  private val masters: MasterEntityResolver,
  observers: List<KillObserver> = emptyList(),
) : OwedToOwner {

  private val onTheMaster = observers.filter { it.countsOnTheMaster }

  override val kind = 6

  override fun take(world: World, owed: (ghostId: EntityId, ownerNodeId: Int, payload: ByteArray) -> Unit) {
    world.takeOwed(KillDue::class).forEach { owed(it.entityId, it.ownerNodeId, encode(it.due.kill)) }
  }

  /** @param entityId who earned it: a master, or a bestia whose master may be played on this node */
  override fun give(world: World, entityId: EntityId, payload: ByteArray) {
    val master = masters.masterEntityOf(world, entityId)?.takeUnless(world::isGhost) ?: return
    val kill = decode(payload).copy(creditedMasters = setOf(master))

    onTheMaster.forEach { it.onKill(world, kill) }
  }

  companion object {

    /** Without who earned it: the receiving node is told that per entity. */
    fun encode(kill: KillFact): ByteArray {
      val bytes = ByteArrayOutputStream()
      val out = DataOutputStream(bytes)
      out.writeLong(kill.speciesId)
      out.writeLong(kill.position.x)
      out.writeLong(kill.position.y)
      out.writeLong(kill.position.z)
      out.writeInt(kill.level)
      out.writeBoolean(kill.boss)
      out.writeBoolean(kill.event != null)
      kill.event?.let {
        out.writeUTF(it.event)
        out.writeLong(it.subjectId)
      }
      out.writeBoolean(kill.denFeatureId != null)
      kill.denFeatureId?.let(out::writeLong)
      out.writeInt(kill.damageShares.size)
      kill.damageShares.forEach { (attacker, share) ->
        out.writeLong(attacker)
        out.writeFloat(share)
      }

      return bytes.toByteArray()
    }

    fun decode(payload: ByteArray): KillFact {
      val input = DataInputStream(ByteArrayInputStream(payload))

      return KillFact(
        speciesId = input.readLong(),
        position = Vec3L(input.readLong(), input.readLong(), input.readLong()),
        creditedMasters = emptySet(),
        level = input.readInt(),
        boss = input.readBoolean(),
        event = if (input.readBoolean()) EventCreature(input.readUTF(), input.readLong()) else null,
        denFeatureId = if (input.readBoolean()) input.readLong() else null,
        damageShares = List(input.readInt()) { input.readLong() to input.readFloat() }.toMap(),
      )
    }
  }
}
