package net.bestia.zone.faction.covenant

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.doomsday.DoomEnding
import net.bestia.zone.doomsday.WorldEndedEvent
import net.bestia.zone.doomsday.persistence.WorldLegacy
import net.bestia.zone.doomsday.persistence.WorldLegacyRepository
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRecord
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.PersistedWorld
import net.bestia.zone.world.persistence.WorldRepository
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals

class CovenantWorldEndTest {

  private val records = mockk<CovenantWeekRepository>()
  private val masters = mockk<MasterRepository> { every { countByFaction(any()) } returns 0 }
  private val legacies = mockk<WorldLegacyRepository> { every { save(any<WorldLegacy>()) } answers { firstArg() } }
  private val worlds = mockk<WorldRepository> { every { save(any<PersistedWorld>()) } answers { firstArg() } }
  private val world = mockk<PersistedWorld>(relaxed = true) { every { seed } returns 7 }
  private val worldService = mockk<WorldService> { every { record } returns world }
  private val sut = CovenantWorldEnd(records, masters, legacies, worlds, worldService, FactionConfig())

  private val legacy = WorldLegacy(
    worldName = "Genesis", seed = 7, threat = null, ending = DoomEnding.LOST, daysLived = 300, tPercent = 80,
    townsLost = 0, bornAt = Instant.EPOCH, endedAt = Instant.EPOCH,
  )

  @Test
  fun `the world and its legacy remember the winner and every Order's Advantage Points`() {
    every { records.findAll() } returns listOf(2, 3, 4).map { week ->
      CovenantWeekRecord(week, Faction.CHAOS, score = 50, quota = 40, activeMembers = 3, CovenantResult.MET, 2, leader = true)
    }

    sut.onWorldEnded(WorldEndedEvent(legacy))

    // 6 banked and 20 for a world lost at 80 percent; the others get the catch-up floor of 40 percent.
    assertEquals(listOf(26, 11, 11), Faction.entries.map { legacy.advantageOf(it) })
    assertEquals(Faction.CHAOS, legacy.winningFaction)
    verify { legacies.save(legacy) }
    verify { world.winningFaction = Faction.CHAOS }
    verify { worlds.save(world) }
  }

  @Test
  fun `a failure leaves the world end alone`() {
    every { records.findAll() } throws IllegalStateException("database gone")

    sut.onWorldEnded(WorldEndedEvent(legacy))

    assertEquals(null, legacy.winningFaction)
  }
}
