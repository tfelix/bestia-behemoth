package net.bestia.zone.battle.ecs.level

import net.bestia.protocol.LevelComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG

data class LevelComponentSMSG(
  override val entityId: Long,
  val level: Int,
) : EntitySMSG {
  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val levelComponent = LevelComponentSMSGProto.LevelComponentSMSG.newBuilder()
      .setLevel(level)

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setLevel(levelComponent))
  }
}
