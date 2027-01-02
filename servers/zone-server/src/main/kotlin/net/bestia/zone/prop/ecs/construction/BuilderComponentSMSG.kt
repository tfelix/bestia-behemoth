package net.bestia.zone.prop.ecs.construction

import net.bestia.protocol.BuilderComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.util.EntityId

/** Somebody works on a site or mends a structure. Sent by [Building] and by `Repairing`. */
data class BuilderComponentSMSG(
  override val entityId: Long,
  val targetEntityId: EntityId,
  val removed: Boolean = false,
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val builder = BuilderComponentSMSGProto.BuilderComponentSMSG.newBuilder()
      .setTargetEntityId(targetEntityId)
      .setRemoved(removed)

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setBuilder(builder))
  }
}
