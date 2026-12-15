package net.bestia.zone.battle.ecs.status

import net.bestia.protocol.BaseStatusValuesSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.message.EntitySMSG

data class BaseStatusValuesComponentSMSG(
  override val entityId: Long,
  val strength: Int,
  val intelligence: Int,
  val vitality: Int,
  val dexterity: Int,
  val willpower: Int,
  val agility: Int
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val baseStatusValues = BaseStatusValuesSMSGProto.BaseStatusValuesSMSG.newBuilder()
      .setStrength(strength)
      .setIntelligence(intelligence)
      .setVitality(vitality)
      .setDexterity(dexterity)
      .setWillpower(willpower)
      .setAgility(agility)

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setBaseStatusValues(baseStatusValues))
  }
}
