package net.bestia.zone.entity.ecs

import net.bestia.protocol.VisualComponentProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG

data class VisualComponentSMSG(
  override val entityId: Long,
  val kind: VisualKind,
  val visualId: Long,
  val itemLevel: Int = 0,
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val visual = VisualComponentProto.VisualComponent.newBuilder()
      .setKind(kind.toBnet())
      .setId(visualId)
      .setItemLevel(itemLevel)
      .build()

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setVisual(visual))
  }
}
