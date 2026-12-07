package net.bestia.zone.blackboard.bounty

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.blackboard.AssignedCommissions
import net.bestia.zone.blackboard.BlackboardConfig
import net.bestia.zone.blackboard.BoardEscrow
import net.bestia.zone.blackboard.CommissionExp
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.economy.SharedPurse
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestSigner
import net.bestia.zone.quest.QuestStatus
import org.junit.jupiter.api.Test
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import kotlin.test.assertTrue

class BountyCommissionsTest {

  private val posting = BlackboardPosting(
    QUEST, ISSUER, coinsEach = 0, payLeft = 1_000, feePaid = 50, deadline = Instant.parse("2026-12-05T12:00:00Z"),
    kind = CommissionKind.BOUNTY,
  )
  private val postings = mockk<BlackboardPostingRepository>(relaxed = true) {
    every { findLockedByQuestId(QUEST) } returns posting
  }
  private val quests = mockk<QuestService>(relaxed = true) {
    every { signersOf(QUEST) } returns setOf(QuestSigner(ALICE), QuestSigner(BOB, BLOBBY))
    every { isAssigned(QUEST) } returns false
    every { expRewardOf(QUEST) } returns 400
  }
  private val escrow = mockk<BoardEscrow>(relaxed = true)
  private val assigned = mockk<AssignedCommissions>(relaxed = true)
  private val transactions = mockk<TransactionTemplate>().also { template ->
    every { template.execute<Any?>(any()) } answers {
      firstArg<TransactionCallback<Any?>>().doInTransaction(mockk<TransactionStatus>(relaxed = true))
    }
  }

  private val commissionExp = mockk<CommissionExp>(relaxed = true)
  private val bounties = BountyCommissions(
    quests, postings, escrow, commissionExp, mockk(relaxed = true), mockk(relaxed = true), assigned,
    mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
    mockk(relaxed = true), BlackboardConfig(), transactions,
  )

  @Test
  fun `an open lair bounty pays its whole reward to the signer who dealt the most damage`() {
    bounties.lairKilled(QUEST, mapOf(QuestSigner(ALICE) to 0.3f, QuestSigner(BOB, BLOBBY) to 0.1f, QuestSigner(STRANGER) to 0.6f))

    verify(exactly = 1) { escrow.payInto(any(), any()) }
    verify { escrow.payInto(SharedPurse.Owner(ALICE, null, null), 1_000) }
    verify { commissionExp.pay(BOB, QUEST, 100, BLOBBY) }
    verify { quests.end(QUEST, QuestStatus.COMPLETED) }
    assertTrue(posting.settled)
  }

  @Test
  fun `a boss no signer hurt ends the bounty and sends the reward home`() {
    bounties.lairKilled(QUEST, mapOf(QuestSigner(STRANGER) to 1f))

    verify { assigned.targetGone(posting) }
  }

  @Test
  fun `an assigned lair bounty pays its accepter when it hit the boss at all`() {
    every { quests.isAssigned(QUEST) } returns true
    posting.accepterMasterId = ALICE

    bounties.lairKilled(QUEST, mapOf(QuestSigner(ALICE) to 0.2f, QuestSigner(STRANGER) to 0.8f))
    verify { assigned.complete(QUEST) }

    bounties.lairKilled(QUEST, mapOf(QuestSigner(STRANGER) to 1f))
    verify { assigned.targetGone(posting) }
  }

  @Test
  fun `an outlaw bounty pays its whole reward to a signer who killed the outlaw`() {
    bounties.outlawKilled(QUEST, ALICE)

    verify { escrow.payInto(SharedPurse.Owner(ALICE, null, null), 1_000) }
    verify { quests.end(QUEST, QuestStatus.COMPLETED) }
  }

  @Test
  fun `an outlaw killed by somebody who did not sign leaves the bounty open`() {
    bounties.outlawKilled(QUEST, STRANGER)

    verify(exactly = 0) { escrow.payInto(any(), any()) }
    verify(exactly = 0) { quests.end(any(), any()) }
  }

  private companion object {
    const val QUEST = 7L
    const val ISSUER = 10L
    const val ALICE = 1L
    const val BOB = 2L
    const val STRANGER = 3L
    const val BLOBBY = 77L
  }
}
