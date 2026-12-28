package net.bestia.zone.casting

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PitchStallTest {

  private val world = testWorld()
  private val seller = world.createEntity { id -> add(id, Account(SELLER_ACCOUNT)) }
  private val messages = mockk<OutMessageProcessor>(relaxed = true)
  private val stallPitching = mockk<StallPitching>()
  private val services = mockk<SkillWorldServices>(relaxed = true) {
    every { messages } returns this@PitchStallTest.messages
    every { stalls } returns stallPitching
  }
  private val sut = BudgetedSkillWorld(world, SkillBudget(64, 32, 250L), services, casterId = seller, skillId = 1L, skillLevel = 1)

  @Test
  fun `a stall that stands refuses nothing`() {
    every { stallPitching.pitch(world, seller, 3, 60) } returns null

    assertNull(sut.pitchStall(maxListings = 3, seconds = 60))
    verify(exactly = 0) { messages.sendToPlayer(any(), any<OperationErrorSMSG>()) }
  }

  @Test
  fun `a refused stall is told to its seller`() {
    every { stallPitching.pitch(world, seller, 3, 60) } returns OpError.STALL_ALREADY_OPEN

    assertEquals(OpError.STALL_ALREADY_OPEN, sut.pitchStall(maxListings = 3, seconds = 60))
    verify { messages.sendToPlayer(SELLER_ACCOUNT, OperationErrorSMSG(OpError.STALL_ALREADY_OPEN)) }
  }

  private companion object {
    const val SELLER_ACCOUNT = 7L
  }
}
