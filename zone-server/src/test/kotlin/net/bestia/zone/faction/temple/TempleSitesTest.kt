package net.bestia.zone.faction.temple

import net.bestia.zone.cluster.OwnedCells
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.FactionService
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.deed.FactionDeeds
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.ecs.construction.ConstructionSite
import net.bestia.zone.prop.ecs.construction.ProgressCap
import net.bestia.zone.quest.QuestService
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
  private val phases = mockk<TemplePhases> {
    every { capOf(any()) } answers { firstArg<Int>() / 3f }
    every { count } returns 3
    every { materialsOf(any()) } returns mapOf(STONE to 200)
    every { open(any(), any()) } returns QUEST_ID
  }
  private val deliveries = mockk<TempleDeliveries>()
  private val npcs = mockk<TempleNpcs>(relaxed = true)
  private val factions = mockk<FactionService>(relaxed = true)
  private val deeds = mockk<FactionDeeds>(relaxed = true)
  private val rumours = mockk<RumourService>(relaxed = true)
  private val quests = mockk<QuestService>(relaxed = true)
  private val jobs = mockk<AsyncJobExecutor> { every { submit(any<Any>(), any()) } answers { secondArg<() -> Unit>().invoke() } }
  private val view = mockk<WorldView> { every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(world) } }
  private val ownedCells = mockk<OwnedCells> { every { owns(any<Vec3L>()) } returns true }
  private val sites = TempleSites(
    temples, npcs, mockk(relaxed = true), placement, phases, deliveries, quests, factions, mockk(relaxed = true), deeds, rumours, structures,
    mockk<WorldService> { every { config } returns WorldConfig(seed = 1L, chunkSize = 32) },
    jobs, view,
    FactionConfig(temples = FactionConfig.Temples(siteIdleHours = 72, rankPointsPerUnit = 1)),
    ownedCells,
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
    assertEquals(ProgressCap(0f), world.get(site, ProgressCap::class), "no work before the first phase's materials")
    assertEquals(QUEST_ID, temples.all().single().questId)
    verify { rumours.post(RumourKind.TEMPLE_RISING, 1_000, 1_000, any(), any()) }
  }

  @Test
  fun `a member who brings the last of a phase's materials gains rank but no EXP, and the work may go a third further`() {
    val site = site(active = false)
    temples.put(temples.all().single().copy(questId = QUEST_ID))
    val member = member(Faction.ETERNITY, carriedStone = 50)
    every { deliveries.deliver(5L, QUEST_ID, mapOf(STONE to 50)) } returns TempleDeliveries.Delivery(mapOf(STONE to 50), phaseComplete = true)

    assertTrue(sites.offerMaterials(world, member, site))

    assertEquals(0, world.get(member, Inventory::class)!!.getItems().sumOf { it.amount })
    assertNull(world.get(member, GainExp::class))
    verify { factions.addRankPoints(world, member, 50) }
    assertEquals(ProgressCap(1 / 3f), world.get(site, ProgressCap::class))
    assertEquals(1, temples.all().single().phasesDelivered)
    verify { phases.open(any(), 1) }
  }

  @Test
  fun `a finished site becomes its Order's temple with its people, which counts as a deed`() {
    val site = site(active = false)

    sites.stand(world, site, STRUCTURE_ID)

    assertFalse(world.isAlive(site))
    assertTrue(entries.isEmpty())
    assertTrue(temples.all().single().standing)
    var temple: EntityId? = null
    world.each(StandingTemple::class) { id, _ -> temple = id }
    assertEquals(FactionOwned(Faction.ETERNITY), world.get(temple!!, FactionOwned::class))
    verify { deeds.credit(FactionDeed.TEMPLE_BUILT, 4, Faction.ETERNITY) }
    verify { npcs.raise(world, temples.all().single()) }
  }

  @Test
  fun `a standing temple never crumbles`() {
    site(active = false, workedAt = now.minusSeconds(100 * 3600))
    temples.put(temples.all().single().copy(standing = true))
    entries.clear()

    sites.expire(world)

    assertEquals(1, temples.all().size)
  }

  @Test
  fun `a click without materials, or by a rival, is no delivery`() {
    val site = site(active = false)
    temples.put(temples.all().single().copy(questId = QUEST_ID))

    assertFalse(sites.offerMaterials(world, member(Faction.ETERNITY, carriedStone = 0), site))
    assertFalse(sites.offerMaterials(world, member(Faction.CHAOS, carriedStone = 50), site))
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
  fun `another node's site is not judged, its structure is not loaded here`() {
    site(active = false)
    entries.clear()
    every { ownedCells.owns(any<Vec3L>()) } returns false

    sites.expire(world)

    assertEquals(1, temples.all().size)
  }

  @Test
  fun `a restored site belongs to its Order again`() {
    val site = site(active = false)

    sites.restoreOwners(world)

    assertEquals(FactionOwned(Faction.ETERNITY), world.get(site, FactionOwned::class))
  }

  private fun member(faction: Faction, carriedStone: Int): EntityId {
    val stone = Inventory.Item(itemId = STONE, amount = carriedStone, uniqueId = 0, stackable = true)
    return world.createEntity { id ->
      add(id, Master(masterId = 5, name = "Ash"))
      add(id, FactionMembership(faction))
      add(id, Position.fromVec3(Vec3L(1_001, 1_000, 0)))
      add(id, Inventory(if (carriedStone > 0) mutableListOf(stone) else mutableListOf()))
    }
  }

  private fun site(active: Boolean, workedAt: Instant = now): Long {
    entries[STRUCTURE_ID] = StructureEntry(
      STRUCTURE_ID, StaticEntityKind.TEMPLE_SITE, ownerMasterId = 5L, ownerAccountId = 7L,
      position = Vec3L(1_000, 1_000, 0), yaw = 0f, totalBuildSeconds = 72_000f, remainingBuildSeconds = 72_000f,
    )
    temples.put(Temple(STRUCTURE_ID, Faction.ETERNITY, 4, Vec3L(1_000, 1_000, 0), 5L, workedAt, workedAt))

    return world.createEntity { id ->
      add(id, PlayerStructureIdentity(STRUCTURE_ID, ownerAccountId = 7L, ownerMasterId = 5L))
      add(id, Position.fromVec3(Vec3L(1_000, 1_000, 0)))
      add(id, ConstructionSite(StaticEntityKind.TEMPLE_SITE, 5L, STRUCTURE_ID, 0f, 72_000f, 72_000f).also { it.active = active })
    }
  }

  private companion object {
    const val STRUCTURE_ID = 40L
    const val QUEST_ID = 77L
    const val STONE = 31L
  }
}
