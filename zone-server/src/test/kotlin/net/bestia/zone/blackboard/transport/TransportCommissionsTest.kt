package net.bestia.zone.blackboard.transport

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.blackboard.AssignedCommissions
import net.bestia.zone.blackboard.BlackboardConfig
import net.bestia.zone.blackboard.BoardVisit
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.quest.QuestService
import org.junit.jupiter.api.Test
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TransportCommissionsTest {

  private val posting = BlackboardPosting(
    QUEST, ISSUER, coinsEach = 0, payLeft = 500, feePaid = 25, deadline = Instant.parse("2026-12-03T12:00:00Z"),
    kind = CommissionKind.TRANSPORT, collateral = 200, originSettlement = HOME, destinationSettlement = AWAY,
    cargoLevel = 12, cargo = ItemContainer(ItemContainer.Type.MAIL),
  ).apply {
    accepterMasterId = ACCEPTER
    crateInstanceId = CRATE_ID
  }

  /** Runs the type's part of signing against the posting, as the real signing does inside its transaction. */
  private val assigned = mockk<AssignedCommissions>(relaxed = true) {
    every { sign(any(), QUEST, any()) } answers { thirdArg<(BlackboardPosting) -> OpError?>().invoke(posting) }
  }
  private val postings = mockk<BlackboardPostingRepository>(relaxed = true) {
    every { findAllByAccepterMasterIdAndDestinationSettlementAndSettledFalse(ACCEPTER, AWAY) } returns listOf(posting)
    every { findLockedByCrateInstanceId(CRATE_ID) } answers { posting.takeIf { it.crateInstanceId == CRATE_ID } }
  }
  private val inventory = mockk<InventoryService>(relaxed = true) {
    every { destroyInstance(ACCEPTER, CRATE_ID, null) } returns true
  }
  private val cargo = mockk<TransportCargo>(relaxed = true)
  private val quests = mockk<QuestService>(relaxed = true)
  private val transactions = mockk<TransactionTemplate>().also { template ->
    every { template.execute<Any?>(any()) } answers {
      firstArg<TransactionCallback<Any?>>().doInTransaction(mockk<TransactionStatus>(relaxed = true))
    }
  }
  private val world = mockk<WorldView>(relaxed = true).also { view ->
    every { view.read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(mockk(relaxed = true)) }
  }

  private val transports = TransportCommissions(
    assigned, quests, postings, cargo, mockk(relaxed = true), mockk(relaxed = true), inventory,
    mockk(relaxed = true), mockk(relaxed = true),
    mockk(relaxed = true) { every { findById(any()) } returns Optional.empty() },
    mockk(relaxed = true) { every { findById(any()) } returns Optional.empty() },
    mockk(relaxed = true), world, mockk(relaxed = true), BlackboardConfig(), transactions,
  )

  @Test
  fun `a Transport is picked up only in the town its goods were packed in`() {
    assertEquals(OpError.TRANSPORT_PICK_UP_ELSEWHERE, transports.sign(visit(ACCEPTER, settlement = AWAY), QUEST))
  }

  @Test
  fun `delivering in the destination hands the goods to the issuer and completes the job`() {
    assertEquals(1, transports.deliver(ACCEPTER, workerBestiaId = null, carrierEntityId = 70, settlement = AWAY))

    verify { cargo.handOver(posting, ISSUER) }
    verify { assigned.complete(QUEST) }
    assertNull(posting.crateInstanceId)
  }

  @Test
  fun `only the bestia that took a Transport on hands its crate over`() {
    posting.accepterBestiaId = BLOBBY
    every { inventory.destroyInstance(ACCEPTER, CRATE_ID, BLOBBY) } returns true

    assertEquals(0, transports.deliver(ACCEPTER, workerBestiaId = null, carrierEntityId = 70, settlement = AWAY))
    assertEquals(1, transports.deliver(ACCEPTER, workerBestiaId = BLOBBY, carrierEntityId = 90, settlement = AWAY))
  }

  @Test
  fun `an accepter who breaks its crate open gives the job up`() {
    transports.breakOpen(ACCEPTER, CRATE_ID, Vec3L(0, 0, 0))

    verify { quests.abandon(ACCEPTER, QUEST) }
    verify(exactly = 0) { assigned.fail(any()) }
  }

  @Test
  fun `a thief who breaks a crate open fails the job, as a genuine attempt`() {
    transports.breakOpen(THIEF, CRATE_ID, Vec3L(0, 0, 0))

    verify { assigned.fail(posting) }
    verify(exactly = 0) { quests.abandon(any(), any()) }
  }

  private fun visit(masterId: Long, settlement: Int): BoardVisit {
    return BoardVisit(
      accountId = masterId, masterId = masterId, masterEntityId = masterId * 10, masterName = "M$masterId",
      boardEntityId = 200, placeName = "Ashford", settlement = settlement,
    )
  }

  private companion object {
    const val QUEST = 7L
    const val ISSUER = 10L
    const val ACCEPTER = 11L
    const val THIEF = 12L
    const val CRATE_ID = 900L
    const val BLOBBY = 77L
    const val HOME = 1
    const val AWAY = 2
  }
}
