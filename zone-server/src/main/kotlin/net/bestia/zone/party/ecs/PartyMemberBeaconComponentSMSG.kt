package net.bestia.zone.party.ecs

import net.bestia.bnet.proto.PartyMemberBeaconSMSGProto
import net.bestia.bnet.proto.StateBatchSmsgProto
import net.bestia.bnet.proto.Vec3OuterClass
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntitySMSG

data class PartyMemberBeaconComponentSMSG(
  override val entityId: Long,
  val position: Vec3L,
  val masterId: Long,
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val position = Vec3OuterClass.Vec3.newBuilder()
      .setX(position.x)
      .setY(position.y)
      .setZ(position.z)
      .build()

    val beacon = PartyMemberBeaconSMSGProto.PartyMemberBeaconSMSG.newBuilder()
      .setPosition(position)
      .setMasterId(masterId)
      .build()

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setPartyMemberBeacon(beacon))
  }
}
