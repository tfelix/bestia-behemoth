package net.bestia.zone.postal.office

import net.bestia.zone.postal.office.upgrade.OfficeUpgradeService
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.PostOfficeOpenSmsgProto
import net.bestia.zone.message.SMSG
import net.bestia.zone.util.EntityId

data class PostOfficeOpenSMSG(
  val postmasterEntityId: EntityId,
  val officeName: String,
  val level: Int,
  val homeOfficeName: String,
  val isHome: Boolean,
  /** The next level of a player town's office, or null. */
  val upgrade: OfficeUpgradeService.Progress? = null,
) : SMSG {

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    return EnvelopeProto.Envelope.newBuilder()
      .setPostOfficeOpen(
        PostOfficeOpenSmsgProto.PostOfficeOpenSMSG.newBuilder()
          .setPostmasterEntityId(postmasterEntityId)
          .setOfficeName(officeName)
          .setLevel(level)
          .setHomeOfficeName(homeOfficeName)
          .setIsHome(isHome)
          .apply { this@PostOfficeOpenSMSG.upgrade?.let { setUpgrade(it.toProto()) } }
      )
      .build()
  }
}

private fun OfficeUpgradeService.Progress.toProto(): PostOfficeOpenSmsgProto.OfficeUpgrade {
  return PostOfficeOpenSmsgProto.OfficeUpgrade.newBuilder()
    .setToLevel(toLevel)
    .addAllMaterials(materials.map {
      PostOfficeOpenSmsgProto.UpgradeMaterial.newBuilder().setItemId(it.itemId).setNeeded(it.needed).setHeld(it.held).build()
    })
    .setWorkDoneSeconds(workDoneSeconds)
    .setWorkSeconds(workSeconds)
    .setNeedsLevel(needs.name)
    .setTownIsReady(townIsReady)
    .build()
}
