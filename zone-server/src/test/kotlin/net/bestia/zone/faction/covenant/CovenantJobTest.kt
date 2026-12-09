package net.bestia.zone.faction.covenant

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.worldgen.core.Faction
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.DeedTallies
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.temple.Temple
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Test
import java.time.Instant

class CovenantJobTest {

  private val weeks = mockk<CovenantWeeks> { every { current() } returns 3 }
  private val records = mockk<CovenantWeekRepository> { every { findTopByOrderByWeekDesc() } returns null }
  private val scoring = mockk<CovenantScoring>(relaxed = true)
  private val standing = mockk<CovenantStanding>(relaxed = true)
  private val temple = Temple(40L, Faction.CIRCLE, 6, Vec3L(1, 2, 3), 5L, Instant.EPOCH, Instant.EPOCH, standing = true)
  private val site = Temple(41L, Faction.CHAOS, 7, Vec3L(1, 2, 3), 5L, Instant.EPOCH, Instant.EPOCH)
  private val temples = mockk<TempleRegistry> { every { all() } returns listOf(temple, site) }
  private val tallies = mockk<DeedTallies>(relaxed = true)
  private val world = mockk<WorldView> { every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(mockk()) } }
  private val sut = CovenantJob(weeks, records, scoring, standing, BootCompletion(), temples, tallies, world, FactionConfig())

  @Test
  fun `a standing citadel counts on its own and doubles its Order's temples`() {
    val citadel = Temple(42L, Faction.CIRCLE, 8, Vec3L(1, 2, 3), 5L, Instant.EPOCH, Instant.EPOCH, standing = true, citadel = true)
    every { temples.all() } returns listOf(temple, citadel)
    every { weeks.current() } returns 1

    sut.scoreDue()

    verify { tallies.add(FactionDeed.TEMPLE_STANDING, Faction.CIRCLE, 6, 0, 40) }
    verify { tallies.add(FactionDeed.CITADEL_STANDING, Faction.CIRCLE, 8, 0, 60) }
  }

  @Test
  fun `every week that ended is scored, each after its standing temples counted for it`() {
    sut.scoreDue()

    verifyOrder {
      tallies.add(FactionDeed.TEMPLE_STANDING, Faction.CIRCLE, 6, 0, 20)
      scoring.score(0)
      tallies.add(FactionDeed.TEMPLE_STANDING, Faction.CIRCLE, 6, 2, 20)
      scoring.score(2)
    }
    verify(exactly = 0) { tallies.add(any(), Faction.CHAOS, any(), any(), any()) }
    verify { standing.refresh(3) }
  }

  @Test
  fun `a node without the lease scores nothing and only reads what the week decided`() {
    val boot = BootCompletion().also { it.onReady() }
    val onOtherNode = CovenantJob(weeks, records, scoring, standing, boot, temples, tallies, world, FactionConfig(), leases = { false })

    onOtherNode.run()

    verify(exactly = 0) { scoring.score(any()) }
    verify { standing.refresh(3) }
  }
}
