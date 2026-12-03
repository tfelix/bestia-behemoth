package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.questgen.offer.GraveLeads
import net.bestia.zone.questgen.offer.QuestOffers
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GraveLeadsTest {

  private val lead = QuestOffers.Offer(PLAN_ID, lostRelicPlanPastGrave(artifact = 3, WorldTarget.townsfolk(1), KEEPER))
  private val offers = mockk<QuestOffers> {
    every { leadAt(any()) } returns null
    every { leadAt(WorldTarget.grave(KEEPER)) } returns lead
    every { isHeldBy(any(), any()) } returns false
    every { acceptAt(any(), any(), any()) } returns null
  }

  // Runs each job at once, so the test sees what it did.
  private val jobs = mockk<AsyncJobExecutor> {
    val job = slot<() -> Unit>()
    every { submit(any(), capture(job)) } answers { job.captured() }
  }
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val leads = GraveLeads(offers, jobs, out)

  private val world = testWorld()
  private val knows = KnownFacts()
  private val reader = world.createEntity { id ->
    add(id, Master(masterId = MASTER, name = "Ayla"))
    add(id, Account(ACCOUNT))
    add(id, knows)
  }

  @Test
  fun `a stranger reads only a name on a stone`() {
    assertNull(leads.leadFor(world, reader, KEEPER))
  }

  @Test
  fun `a master who heard of the quest may follow its trail from the keeper's grave`() {
    knows.add(lead.clue)

    assertEquals(PLAN_ID, leads.leadFor(world, reader, KEEPER))
    assertNull(leads.leadFor(world, reader, KEEPER + 1), "another grave is not on the trail")

    assertNull(leads.follow(world, reader, KEEPER, PLAN_ID))
    verify { offers.acceptAt(MASTER, PLAN_ID, WorldTarget.grave(KEEPER)) }
  }

  @Test
  fun `a master already in the race is not offered it again`() {
    knows.add(lead.clue)
    every { offers.isHeldBy(PLAN_ID, MASTER) } returns true

    assertNull(leads.leadFor(world, reader, KEEPER))
    assertEquals(OpError.REQUEST_REFUSED, leads.follow(world, reader, KEEPER, PLAN_ID))
  }

  private companion object {
    const val PLAN_ID = 41L
    const val KEEPER = 7
    const val MASTER = 12L
    const val ACCOUNT = 5L
  }
}
