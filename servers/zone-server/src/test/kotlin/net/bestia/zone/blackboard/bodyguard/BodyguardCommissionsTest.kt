package net.bestia.zone.blackboard.bodyguard

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.blackboard.AssignedCommissions
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPosting
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import org.junit.jupiter.api.Test
import java.time.Instant

class BodyguardCommissionsTest {

  private val posting = BlackboardPosting(
    QUEST, ISSUER, coinsEach = 0, payLeft = 1_000, feePaid = 50, deadline = Instant.parse("2026-12-05T12:00:00Z"),
    kind = CommissionKind.BODYGUARD, collateral = 600,
  )
  private val postings = mockk<BlackboardPostingRepository> { every { findLockedByQuestId(QUEST) } returns posting }
  private val assigned = mockk<AssignedCommissions> { every { fail(posting) } answers { posting.settled = true } }
  private val commissions = BodyguardCommissions(assigned, postings, mockk(), mockk(), mockk())

  @Test
  fun `a second death on the road pays nobody again`() {
    repeat(2) { commissions.issuerDied(QUEST) }

    verify(exactly = 1) { assigned.fail(posting) }
  }

  private companion object {
    const val QUEST = 7L
    const val ISSUER = 10L
  }
}
