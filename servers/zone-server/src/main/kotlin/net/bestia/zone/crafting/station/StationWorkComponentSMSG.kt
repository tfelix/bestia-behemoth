package net.bestia.zone.crafting.station

import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.protocol.StationWorkComponentSmsg
import net.bestia.protocol.Vec3OuterClass
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntitySMSG

data class StationWorkComponentSMSG(
  override val entityId: Long,
  val work: CastWork,
  val station: Vec3L,
  val removed: Boolean = false,
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val stationWork = StationWorkComponentSmsg.StationWorkComponentSMSG.newBuilder()
      .setWork(work)
      .setStation(Vec3OuterClass.Vec3.newBuilder().setX(station.x).setY(station.y).setZ(station.z))
      .setRemoved(removed)

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setStationWork(stationWork))
  }
}
