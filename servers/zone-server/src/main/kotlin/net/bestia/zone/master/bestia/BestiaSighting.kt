package net.bestia.zone.master.bestia

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import java.io.DataInputStream
import java.io.DataOutputStream

/** A bestia as the node that simulates it sees it now. */
class BestiaSighting(
  val playerBestiaId: PlayerBestiaId,
  val entityId: EntityId,
  val level: Int,
  val position: Vec3L,
  val activity: BestiaActivity?,
) {

  fun writeTo(out: DataOutputStream) {
    out.writeLong(playerBestiaId)
    out.writeLong(entityId)
    out.writeInt(level)
    out.writeLong(position.x)
    out.writeLong(position.y)
    out.writeLong(position.z)
    out.writeBoolean(activity != null)
    activity?.let { writeActivity(out, it) }
  }

  private fun writeActivity(out: DataOutputStream, activity: BestiaActivity) {
    out.writeUTF(activity.kind)
    out.writeUTF(activity.item.orEmpty())
    out.writeInt(activity.done ?: NONE)
    out.writeInt(activity.total ?: NONE)
    out.writeUTF(activity.station.orEmpty())
    out.writeUTF(activity.pause.orEmpty())
  }

  companion object {
    private const val NONE = -1

    fun readFrom(input: DataInputStream): BestiaSighting {
      return BestiaSighting(
        playerBestiaId = input.readLong(),
        entityId = input.readLong(),
        level = input.readInt(),
        position = Vec3L(input.readLong(), input.readLong(), input.readLong()),
        activity = if (input.readBoolean()) readActivity(input) else null,
      )
    }

    private fun readActivity(input: DataInputStream): BestiaActivity {
      return BestiaActivity(
        kind = input.readUTF(),
        item = input.readUTF().ifEmpty { null },
        done = input.readInt().takeUnless { it == NONE },
        total = input.readInt().takeUnless { it == NONE },
        station = input.readUTF().ifEmpty { null },
        pause = input.readUTF().ifEmpty { null },
      )
    }
  }
}
