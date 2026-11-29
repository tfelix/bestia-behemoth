package net.bestia.zone.faction.deed

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.FactionService
import net.bestia.zone.faction.covenant.CovenantAttendance
import net.bestia.zone.faction.influence.FactionInfluence
import net.bestia.zone.faction.warzone.WarZones
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class FactionDeedsTest {

  private val world = testWorld()
  private val sessions = ConnectionInfoService()
  private val tallies = mockk<DeedTallies>(relaxed = true)
  private val weeks = mockk<CovenantWeeks> { every { current() } returns 2 }
  private val jobs = mockk<AsyncJobExecutor> {
    every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }
  private val warZones = mockk<WarZones>(relaxed = true)
  private val influence = mockk<FactionInfluence>(relaxed = true)
  private val attendance = mockk<CovenantAttendance>(relaxed = true)
  private val sut = FactionDeeds(
    FactionConfig(), FactionService(FactionConfig()), weeks, tallies, warZones, influence, attendance, jobs, sessions,
  )

  @Test
  fun `a member's deed goes to the Order's tally for this week and to the master's rank`() {
    val sealer = master(Faction.ETERNITY, rankPoints = 5)

    sut.record(world, sealer, FactionDeed.RIFT_SEALED, province = 7)

    verify { tallies.add(FactionDeed.RIFT_SEALED, Faction.ETERNITY, 7, 2, 10) }
    assertEquals(15, rankOf(sealer))
    verify { attendance.attend(2, Faction.ETERNITY, MASTER_ID) }
  }

  @Test
  fun `a deed at a site is told to the war zones, one the Order does not earn is not`() {
    val kindler = master(Faction.CHAOS)
    val site = DeedSite("rift:1", Vec3L(5, 6, 7))

    sut.record(world, kindler, FactionDeed.RIFT_KINDLED, province = 7, site)
    sut.record(world, kindler, FactionDeed.RIFT_SEALED, province = 7, site)

    verify(exactly = 1) { warZones.siteDeed(any(), any(), any()) }
    verify { warZones.siteDeed("rift:1", Faction.CHAOS, Vec3L(5, 6, 7)) }
  }

  @Test
  fun `the Order's own deed adds to its tally but to nobody's rank`() {
    sut.credit(FactionDeed.KINDLED_RIFT_COLLAPSED, province = 7)

    verify { tallies.add(FactionDeed.KINDLED_RIFT_COLLAPSED, Faction.CHAOS, 7, 2, 10) }
    verify { influence.refresh() }
  }

  @Test
  fun `an hour of a Temper adds to the Circle's tally, weighed by the contest`() {
    sut.creditContested(FactionDeed.RIFT_TEMPERED, province = 7)

    verify { tallies.addContested(FactionDeed.RIFT_TEMPERED, Faction.CIRCLE, 7, 2, 3, 2) }
  }

  @Test
  fun `a deed of another Order's kind earns nothing`() {
    val sealer = master(Faction.CHAOS)

    sut.record(world, sealer, FactionDeed.RIFT_SEALED, province = 7)

    verify(exactly = 0) { tallies.add(any(), any(), any(), any(), any()) }
    assertEquals(0, rankOf(sealer))
  }

  @Test
  fun `an unsworn master earns nothing`() {
    val sealer = master(faction = null)

    sut.record(world, sealer, FactionDeed.RIFT_SEALED, province = 7)

    verify(exactly = 0) { tallies.add(any(), any(), any(), any(), any()) }
  }

  @Test
  fun `a bestia's deed is its master's`() {
    val owner = master(Faction.ETERNITY)
    val bestia = world.createEntity { id ->
      add(id, Account(accountId = ACCOUNT))
      add(id, OwnedBestia(MASTER_ID, playerBestiaId = 1))
    }

    sut.record(world, bestia, FactionDeed.RIFT_SEALED, province = 7)

    assertEquals(10, rankOf(owner))
  }

  private fun master(faction: Faction?, rankPoints: Long = 0): EntityId {
    val entity = world.createEntity { id ->
      add(id, Account(accountId = ACCOUNT))
      add(id, Master(masterId = MASTER_ID, name = "Sealer"))
      add(id, FactionMembership(faction, rankPoints = rankPoints))
    }
    sessions.activateSession(ACCOUNT, MASTER_ID, entity)

    return entity
  }

  private fun rankOf(master: EntityId): Long {
    return world.get(master, FactionMembership::class)!!.rankPoints
  }

  private companion object {
    const val ACCOUNT = 3L
    const val MASTER_ID = 300L
  }
}
