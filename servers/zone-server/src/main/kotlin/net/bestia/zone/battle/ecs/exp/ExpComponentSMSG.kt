package net.bestia.zone.battle.ecs.exp

import net.bestia.protocol.ExpComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG

data class ExpComponentSMSG(
  override val entityId: Long,
  val exp: Int,
  val requiredExpNextLevel: Int
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val expComponent = ExpComponentSMSGProto.ExpComponentSMSG.newBuilder()
      .setExp(exp)
      .setRequiredExpNextLevel(requiredExpNextLevel)

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setExp(expComponent))
  }
}