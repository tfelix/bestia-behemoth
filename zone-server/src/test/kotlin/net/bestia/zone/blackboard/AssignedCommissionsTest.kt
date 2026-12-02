package net.bestia.zone.blackboard

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.SharedPurse
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ItemHolder
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.postal.parcel.ParcelService
import net.bestia.zone.quest.AssignedQuestDroppedEvent
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.quest.QuestWorker
import net.bestia.zone.quest.persistence.Quest
import net.bestia.zone.text.TextRef
import org.junit.jupiter.api.Test
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssignedCommissionsTest {

  private val now = Instant.parse("2026-12-02T12:00:00Z")
  private val config = BlackboardConfig()

  private val rows = ArrayList<BlackboardPosting>()
  private val postings = mockk<BlackboardPostingRepository>(relaxed = true) {
    val saved = slot<BlackboardPosting>()
    every { save(capture(saved)) } answers { saved.captured.also { rows += it } }
    every { findLockedByQuestId(any()) } answers { rows.firstOrNull { it.questId == firstArg() } }
    every { countByPosterMasterIdAndSettledFalse(any()) } answers { rows.count { it.posterMasterId == firstArg() && !it.settled }.toLong() }
  }

  private val drafts = ArrayList<QuestDraft>()
  private val quests = mockk<QuestService>(relaxed = true) {
    val draft = slot<QuestDraft>()
    every { create(capture(draft)) } answers {
      drafts += draft.captured
      mockk<Quest> { every { id } returns QUEST }
    }
    every { assign(any(), any(), any()) } returns null
    every { deadlineOf(QUEST) } returns now.plus(JOB)
  }

  private val inventory = mockk<InventoryService>(relaxed = true) {
    every { consumeAll(any(), any(), any()) } returns true
    every { consumeAllFrom(any(), any()) } returns true
  }

  /** Coins sent by post, by recipient. */
  private val mailed = HashMap<Long, Int>()
  private val parcels = mockk<ParcelService>(relaxed = true) {
    every { postInstant(any(), any(), any()) } answers {
      val recipient = firstArg<Long>()
      val parcel = mockk<ItemContainer>(relaxed = true) {
        every { addStackable(any(), any(), any()) } answers { mailed.merge(recipient, secondArg(), Int::plus); Unit }
      }
      thirdArg<(ItemContainer) -> Unit>().invoke(parcel)
    }
  }

  private val world = mockk<WorldView>(relaxed = true).also { view ->
    every { view.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(mockk(relaxed = true)) }
    // Nobody here is played, so no live bag mirrors the coins.
    every { view.modify<Any?>(any(), any()) } returns false
  }
  private val transactions = mockk<TransactionTemplate>().also { template ->
    every { template.execute<Any?>(any()) } answers {
      firstArg<TransactionCallback<Any?>>().doInTransaction(mockk<TransactionStatus>(relaxed = true))
    }
  }
  private val masters = mockk<MasterEntityResolver> { every { playedMasterEntityOf(any()) } returns null }
  private val coins = mockk<CommodityItems> { every { coinItemId() } returns COIN }
  private val escrow = BoardEscrow(
    quests, postings, coins, mockk<ItemRepository> { every { findById(COIN) } returns Optional.of(mockk<Item>()) },
    parcels, mockk(relaxed = true), SharedPurse(inventory, coins, masters, world), world, transactions,
  )

  private val commissionExp = mockk<CommissionExp>(relaxed = true) { every { estimate(20, EFFORT) } returns 90 }
  private val commissions = AssignedCommissions(
    quests, postings, escrow, commissionExp, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
    mockk<MasterRepository> { every { findById(any()) } returns Optional.empty() }, mockk(relaxed = true), masters, world,
    config, transactions,
  )

  @Test
  fun `the collateral is twenty coins a level, or a quarter of the reward when that is more`() {
    assertEquals(600, BlackboardFees.collateralFor(subjectLevel = 30, reward = 1_000, config))
    assertEquals(2_500, BlackboardFees.collateralFor(subjectLevel = 30, reward = 10_000, config))
  }

  @Test
  fun `posting takes the reward and the fee, and asks the collateral of the quest`() {
    assertNull(commissions.post(visit(POSTER), terms(reward = 1_000)))

    verify { inventory.consumeAllFrom(POSTER, mapOf(ItemHolder.Master to mapOf(COIN to 1_050))) }
    val draft = drafts.single()
    assertTrue(draft.assigned)
    assertEquals(600, draft.stake)
    assertEquals(JOB, draft.jobTime)
    assertEquals(listOf(QuestReward(QuestReward.Kind.COINS, 1_000), QuestReward(QuestReward.Kind.EXP, 90)), draft.rewards)
    assertEquals(1_000, rows.single().payLeft)
  }

  @Test
  fun `a job time the board does not offer is refused`() {
    assertEquals(OpError.REQUEST_REFUSED, commissions.post(visit(POSTER), terms(jobTime = Duration.ofMinutes(5))))
  }

  @Test
  fun `signing takes the collateral and gives the job to the signer alone`() {
    posted()

    assertNull(commissions.sign(visit(ACCEPTER, settlement = TOWN), QUEST))

    verify { inventory.consumeAllFrom(ACCEPTER, mapOf(ItemHolder.Master to mapOf(COIN to 600))) }
    val posting = rows.single()
    assertEquals(ACCEPTER, posting.accepterMasterId)
    assertEquals(TOWN, posting.brokerSettlement)
    assertEquals(now.plus(JOB), posting.deadline)
    assertEquals(OpError.QUEST_TAKEN, commissions.sign(visit(OTHER), QUEST))
  }

  @Test
  fun `a signer short of the collateral is refused`() {
    posted()
    every { inventory.consumeAllFrom(ACCEPTER, any()) } returns false

    assertEquals(OpError.COMMISSION_CANNOT_AFFORD_COLLATERAL, commissions.sign(visit(ACCEPTER), QUEST))
    assertNull(rows.single().accepterMasterId)
  }

  @Test
  fun `a finished job pays the reward and returns the collateral into the bag`() {
    taken()
    every { quests.expRewardOf(QUEST) } returns 90

    assertTrue(commissions.complete(QUEST))

    verify { inventory.grantToOwner(ACCEPTER, null, COIN, 1_600) }
    verify { commissionExp.pay(ACCEPTER, QUEST, 90, null) }
    verify { quests.end(QUEST, QuestStatus.COMPLETED) }
    assertTrue(rows.single().settled)
    assertFalse(commissions.complete(QUEST))
  }

  @Test
  fun `a bestia that took the job on is the one paid for it`() {
    posted()
    val worker = visit(ACCEPTER).copy(worker = QuestWorker(BESTIA, "Blobby"), actorEntityId = 990)
    commissions.sign(worker, QUEST)
    every { quests.expRewardOf(QUEST) } returns 90

    commissions.complete(QUEST)

    verify { quests.assign(ACCEPTER, QUEST, QuestWorker(BESTIA, "Blobby")) }
    verify { inventory.grantToOwner(ACCEPTER, BESTIA, COIN, 1_600) }
    verify { commissionExp.pay(ACCEPTER, QUEST, 90, BESTIA) }
  }

  @Test
  fun `the issuer calls a taken job off only by paying the whole reward`() {
    taken()

    assertNull(commissions.cancel(POSTER, QUEST))

    assertEquals(1_600, mailed[ACCEPTER])
    assertNull(mailed[POSTER])
    verify { quests.end(QUEST, QuestStatus.WITHDRAWN) }
  }

  @Test
  fun `a job that runs out splits the collateral and sends the reward home`() {
    taken()

    commissions.fail(rows.single())

    assertEquals(1_000 + 300, mailed[POSTER])
    assertEquals(300, mailed[ACCEPTER])
    verify { quests.end(QUEST, QuestStatus.FAILED) }
  }

  @Test
  fun `a dropped job leaves the whole collateral with the issuer`() {
    taken()

    commissions.onDropped(AssignedQuestDroppedEvent(QUEST, ACCEPTER))

    assertEquals(1_600, mailed[POSTER])
    assertNull(mailed[ACCEPTER])
    assertTrue(rows.single().settled)
  }

  private fun posted() {
    rows += BlackboardPosting(
      QUEST, POSTER, coinsEach = 0, payLeft = 1_000, feePaid = 50, deadline = now.plus(Duration.ofDays(3)),
      kind = CommissionKind.TRANSPORT, collateral = 600,
    )
  }

  private fun taken() {
    posted()
    rows.single().accepterMasterId = ACCEPTER
    rows.single().brokerSettlement = TOWN
  }

  private fun visit(masterId: Long, settlement: Int? = null): BoardVisit {
    return BoardVisit(
      accountId = masterId, masterId = masterId, masterEntityId = masterId * 10, masterName = "M$masterId",
      boardEntityId = 200, placeName = "Ashford", settlement = settlement,
    )
  }

  private fun terms(reward: Long = 1_000, jobTime: Duration = JOB): AssignedCommissions.Terms {
    val draft = QuestDraft(
      origin = QuestOrigin.BLACKBOARD, title = TextRef("QUEST_TRANSPORT_TITLE"), suggestedLevel = 20,
      deadline = now.plus(Duration.ofDays(3)), objectives = emptyList(), rewards = emptyList(),
    )

    return AssignedCommissions.Terms(CommissionKind.TRANSPORT, reward, days = 3, jobTime, subjectLevel = 30, EFFORT, draft)
  }

  private companion object {
    const val COIN = 1L
    const val QUEST = 7L
    const val POSTER = 10L
    const val ACCEPTER = 11L
    const val OTHER = 12L
    const val BESTIA = 77L
    const val TOWN = 4
    val JOB: Duration = Duration.ofHours(2)
    const val EFFORT = 600.0
  }
}
