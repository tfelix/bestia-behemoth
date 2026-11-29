package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TempleSitesTest {

  private val world = testWorld()
  private val now = Instant.parse("2026-11-29T12:00:00Z")
  private val entries = mutableMapOf<Long, StructureEntry>()
  private val structures = mockk<PlayerStructureRegistry> {
    every { of(any()) } answers { entries[firstArg()] }
    every { remove(any(), any(), any()) } answers { entries.remove(firstArg()) }
  }
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val placement = mockk<TemplePlacement> { every { provinceOf(any()) } returns 4 }
  private val sites = TempleSites(
    temples, placement, structures,
    mockk<WorldService> { every { config } returns WorldConfig(seed = 1L, chunkSize = 32) },
    FactionConfig(temples = FactionConfig.Temples(siteIdleHours = 72)),
    Clock.fixed(now, ZoneOffset.UTC),
  )

  @Test
  fun `a Cornerstone's site belongs to its builder's Order`() {
    val site = site(active = false)
    val builder = world.createEntity { id ->
      add(id, Master(masterId = 5, name = "Ash"))
      add(id, FactionMembership(Faction.CIRCLE))
    }

    sites.found(world, builder, site)

    assertEquals(FactionOwned(Faction.CIRCLE), world.get(site, FactionOwned::class))
    assertEquals(listOf(Faction.CIRCLE to 4), temples.all().map { it.faction to it.provinceIndex })
  }

  @Test
  fun `a site somebody works on stays, one left alone for three days crumbles`() {
    val worked = site(active = true, workedAt = now.minusSeconds(80 * 3600))
    sites.expire(world)
    assertTrue(world.isAlive(worked))
    assertEquals(now, temples.all().single().siteWorkedAt)

    world.get(worked, ConstructionSite::class)!!.active = false
    temples.put(temples.all().single().copy(siteWorkedAt = now.minusSeconds(73 * 3600)))
    sites.expire(world)

    assertFalse(world.isAlive(worked))
    assertTrue(temples.all().isEmpty())
    assertTrue(entries.isEmpty())
  }

  @Test
  fun `a restored site belongs to its Order again`() {
    val site = site(active = false)

    sites.restoreOwners(world)

    assertEquals(FactionOwned(Faction.ETERNITY), world.get(site, FactionOwned::class))
  }

  private fun site(active: Boolean, workedAt: Instant = now): Long {
    entries[STRUCTURE_ID] = StructureEntry(
      STRUCTURE_ID, StaticEntityKind.TEMPLE_SITE, ownerMasterId = 5L, ownerAccountId = 7L,
      position = Vec3L(1_000, 1_000, 0), yaw = 0f, totalBuildSeconds = 72_000f, remainingBuildSeconds = 72_000f,
    )
    temples.put(Temple(STRUCTURE_ID, Faction.ETERNITY, 4, Vec3L(1_000, 1_000, 0), 5L, workedAt, workedAt))

    return world.createEntity { id ->
      add(id, PlayerStructureIdentity(STRUCTURE_ID, ownerAccountId = 7L, ownerMasterId = 5L))
      add(id, ConstructionSite(StaticEntityKind.TEMPLE_SITE, 5L, STRUCTURE_ID, 0f, 72_000f, 72_000f).also { it.active = active })
    }
  }

  private companion object {
    const val STRUCTURE_ID = 40L
  }
}
