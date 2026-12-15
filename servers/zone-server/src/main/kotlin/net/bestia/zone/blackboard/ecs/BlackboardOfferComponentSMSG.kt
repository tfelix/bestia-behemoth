package net.bestia.zone.blackboard.ecs

import net.bestia.protocol.BlackboardOfferComponentSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG

data class BlackboardOfferComponentSMSG(
  override val entityId: Long,
  val levelsLow: Long,
  val levelsHigh: Long,
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val component = BlackboardOfferComponentSMSGProto.BlackboardOfferComponentSMSG.newBuilder()
      .setLevelsLow(levelsLow)
      .setLevelsHigh(levelsHigh)
      .build()

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setBlackboardOffer(component))
  }
}
