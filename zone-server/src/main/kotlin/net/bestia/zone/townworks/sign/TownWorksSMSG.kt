package net.bestia.zone.townworks.sign

import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.bnet.proto.TownWorksSmsgProto
import net.bestia.zone.townworks.TownWork
import net.bestia.zone.townworks.TownWorks
import net.bestia.zone.message.SMSG
import net.bestia.zone.util.EntityId

data class TownWorksSMSG(
  val signEntityId: EntityId,
  val townName: String,
  val works: List<Entry>,
  val minDonation: Long,
  val coinsPerHonor: Long,
  val maxHonorPerWork: Int,
) : SMSG {

  data class Entry(
    val work: TownWork,
    val goal: Long,
    val donated: Long,
    val built: Boolean,
    val yours: Long,
    val terms: List<Long>,
    val plaque: List<TownWorks.Donor>,
  )

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val window = TownWorksSmsgProto.TownWorksSMSG.newBuilder()
      .setSignEntityId(signEntityId)
      .setTownName(townName)
      .setMinDonation(minDonation)
      .setCoinsPerHonor(coinsPerHonor)
      .setMaxHonorPerWork(maxHonorPerWork)
    works.forEach { window.addWorks(it.toProto()) }

    return EnvelopeProto.Envelope.newBuilder()
      .setTownWorks(window)
      .build()
  }

  private fun Entry.toProto(): TownWorksSmsgProto.TownWorkEntry {
    val entry = TownWorksSmsgProto.TownWorkEntry.newBuilder()
      .setWork(work.name)
      .setGoal(goal)
      .setDonated(donated)
      .setBuilt(built)
      .setYours(yours)
      .addAllTerms(terms)
    plaque.forEach { entry.addDonors(TownWorksSmsgProto.TownWorkDonor.newBuilder().setName(it.name).setCoins(it.coins)) }

    return entry.build()
  }
}
