package net.bestia.zone.faction.advantage

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.doomsday.DoomEnding
import net.bestia.zone.doomsday.persistence.WorldLegacy
import net.bestia.zone.doomsday.persistence.WorldLegacyRepository
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals

class FactionAdvantagesTest {

  private val born = Instant.parse("2026-11-29T12:00:00Z")
  private val previous = WorldLegacy(
    worldName = "Genesis", seed = 7, threat = null, ending = DoomEnding.SAVED, daysLived = 300, tPercent = 150,
    townsLost = 0, bornAt = Instant.EPOCH, endedAt = born.minusSeconds(60),
  ).also { it.setAdvantage(Faction.ETERNITY, 120) }
  private val legacies = mockk<WorldLegacyRepository> {
    every { findTopByEndedAtLessThanEqualOrderByEndedAtDesc(born) } returns previous
  }
  private val worldService = mockk<WorldService> { every { record.createdAt } returns born }
  private val sut = FactionAdvantages(legacies, worldService, BootCompletion())

  @Test
  fun `each Order brings the Advantage Points of the world that ended before this one was born`() {
    sut.refresh()

    assertEquals(mapOf(Faction.CHAOS to 0, Faction.ETERNITY to 120, Faction.CIRCLE to 0), Faction.entries.associateWith { sut.pointsOf(it) })
  }

  @Test
  fun `the first world brings nothing`() {
    every { legacies.findTopByEndedAtLessThanEqualOrderByEndedAtDesc(born) } returns null

    sut.refresh()

    assertEquals(0, sut.pointsOf(Faction.ETERNITY))
  }
}
