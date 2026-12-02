package net.bestia.zone.blackboard

import net.bestia.bnet.proto.BlackboardSmsgProto
import net.bestia.bnet.proto.EnvelopeProto
import net.bestia.zone.blackboard.bounty.BountyCommissions
import net.bestia.zone.message.SMSG
import net.bestia.zone.quest.QuestView
import net.bestia.zone.quest.toProto
import net.bestia.zone.util.EntityId

data class BlackboardSMSG(
  val boardEntityId: EntityId,
  val placeName: String,
  val quests: List<QuestView>,
  val terms: Terms,
  val notices: List<EventNotices.Notice> = emptyList(),
  val destinations: List<Destination> = emptyList(),
  val settlement: Int? = null,
  val lairs: List<BountyCommissions.KnownLair> = emptyList(),
  val quote: CommissionQuotes.Quote? = null,
) : SMSG {

  data class Destination(val settlement: Int, val name: String)

  /** What the poster may pick, so the client prices a quest the way the board will. */
  data class Terms(
    val feePercentByDays: Map<Int, Int>,
    val openPostings: Int,
    val maxPostings: Int,
    val maxAmount: Int,
    val maxCoinsEach: Long,
  )

  override fun toBnetEnvelope(): EnvelopeProto.Envelope {
    val board = BlackboardSmsgProto.BlackboardSMSG.newBuilder()
      .setBoardEntityId(boardEntityId)
      .setPlaceName(placeName)
      .addAllQuests(quests.map { it.toProto() })
      .setOpenPostings(terms.openPostings)
      .setMaxPostings(terms.maxPostings)
      .setMaxAmount(terms.maxAmount)
      .setMaxCoinsEach(terms.maxCoinsEach)
    terms.feePercentByDays.toSortedMap().forEach { (days, percent) ->
      board.addRuns(BlackboardSmsgProto.BlackboardRun.newBuilder().setDays(days).setFeePercent(percent))
    }
    notices.forEach { board.addNotices(it.toProto()) }
    destinations.forEach {
      board.addDestinations(BlackboardSmsgProto.BlackboardDestination.newBuilder().setSettlement(it.settlement).setName(it.name))
    }
    board.setSettlement(settlement ?: 0)
    quote?.let {
      board.setQuote(
        BlackboardSmsgProto.BlackboardQuote.newBuilder()
          .setDestination(it.destination)
          .setKm(it.km)
          .setShortestJobMinutes(it.shortestJob.toMinutes().toInt())
          .setSuggestedJobMinutes(it.suggestedJob.toMinutes().toInt())
          .setDangerLevel(it.dangerLevel)
          .setCollateral(it.collateral)
          .setExp(it.exp.toLong()),
      )
    }
    lairs.forEach {
      board.addLairs(
        BlackboardSmsgProto.BlackboardLair.newBuilder().setFeatureId(it.featureId).setSpeciesId(it.speciesId).setX(it.x).setY(it.y),
      )
    }

    return EnvelopeProto.Envelope.newBuilder()
      .setBlackboard(board)
      .build()
  }

  private fun EventNotices.Notice.toProto(): BlackboardSmsgProto.BlackboardNotice {
    return BlackboardSmsgProto.BlackboardNotice.newBuilder()
      .setEventId(eventId)
      .setPlaceName(placeName)
      .setX(x)
      .setY(y)
      .setStage(stage)
      .build()
  }
}
