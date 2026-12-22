package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.damage.HitForm
import net.bestia.zone.battle.damage.HitKind
import net.bestia.zone.battle.damage.HitReach
import net.bestia.zone.util.EntityId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The hits one node staged on its copy of [targetId], on the way to the node that simulates the entity.
 *
 * Enums travel as their ordinal: both nodes run the same build.
 */
class GhostHits(val targetId: EntityId, val hits: List<IncomingDamage.DamageAmount>) {

  fun encode(): ByteArray {
    val bytes = ByteArrayOutputStream()
    val out = DataOutputStream(bytes)
    out.writeLong(targetId)
    out.writeInt(hits.size)
    for (hit in hits) {
      out.writeInt(hit.amount)
      out.writeLong(hit.sourceEntityId)
      out.writeByte(hit.kind.form.ordinal)
      out.writeByte(hit.kind.reach.ordinal)
      out.writeByte(hit.kind.element.ordinal)
      out.writeBoolean(hit.critical)
    }

    return bytes.toByteArray()
  }

  companion object {
    fun decode(payload: ByteArray): GhostHits {
      val input = DataInputStream(ByteArrayInputStream(payload))
      val targetId = input.readLong()
      val hits = List(input.readInt()) {
        val amount = input.readInt()
        val sourceEntityId = input.readLong()
        val kind = HitKind(
          HitForm.entries[input.readByte().toInt()],
          HitReach.entries[input.readByte().toInt()],
          Element.entries[input.readByte().toInt()],
        )
        IncomingDamage.DamageAmount(amount, sourceEntityId, kind, critical = input.readBoolean())
      }

      return GhostHits(targetId, hits)
    }
  }
}
