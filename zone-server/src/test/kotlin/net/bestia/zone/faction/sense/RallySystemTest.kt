package net.bestia.zone.faction.sense

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMark
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.SMSG
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant

class RallySystemTest {

  private var now = Instant.parse("2026-11-29T12:00:00Z")
  private val clock = mockk<Clock> { every { instant() } answers { now } }
  private val rallies = FactionRallies(clock)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val world = testWorld(systems = listOf(RallySystem(rallies, out)))

  @Test
  fun `every member of the Order sees its rally once, members of other Orders never`() {
    member(accountId = 1, Faction.CHAOS)
    member(accountId = 2, Faction.ETERNITY)
    rallies.call(Faction.CHAOS, 20.0, 40.0, "Ash")

    world.tick(2f)
    world.tick(2f)

    verify(exactly = 1) { out.sendToPlayer(1, SenseMarksSMSG(listOf(SenseMark(SenseKind.RALLY, 20.0, 40.0, "Ash")), 3600)) }
    verify(exactly = 0) { out.sendToPlayer(2, any<SMSG>()) }
  }

  @Test
  fun `a member who comes online later sees the rally for the time it has left`() {
    rallies.call(Faction.CHAOS, 20.0, 40.0, "Ash")
    now = now.plus(Duration.ofMinutes(20))
    member(accountId = 1, Faction.CHAOS)

    world.tick(2f)

    verify { out.sendToPlayer(1, SenseMarksSMSG(listOf(SenseMark(SenseKind.RALLY, 20.0, 40.0, "Ash")), 2400)) }
  }

  @Test
  fun `a rally an hour old is over`() {
    member(accountId = 1, Faction.CHAOS)
    rallies.call(Faction.CHAOS, 20.0, 40.0, "Ash")
    now = now.plus(Duration.ofHours(1))

    world.tick(2f)

    verify(exactly = 0) { out.sendToPlayer(any(), any<SMSG>()) }
  }

  private fun member(accountId: Long, faction: Faction) {
    world.createEntity { id ->
      add(id, Account(accountId = accountId))
      add(id, FactionMembership(faction))
    }
  }
}
