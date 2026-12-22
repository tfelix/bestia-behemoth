package net.bestia.zone.spawn.ecs

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Size
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.config.PartyRulesConfig
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.Living
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillDue
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master

/**
 * Who is gone for good when they die, and who is not.
 *
 * The ownership gate carries two rules at once: a player's body stays in the world to be respawned,
 * and killing somebody's pet pays out nothing - an owned bestia is `EntityVisual(BESTIA)` exactly
 * like the wild version, which is all the species lookup behind EXP and loot ever looked at.
 */
class DeathSystemTest {

  private val lootSpawner = mockk<MobLootSpawner>(relaxed = true)
  private val deletionQueue = PersistedEntityDeletionQueue()

  /** Where blood was spilled, so the once-per-death rule can be asserted rather than assumed. */
  private val spilledAt = mutableListOf<Pair<Long, Long>>()

  private val sut = DeathSystem(
    experienceGainCalculator = mockk<ExperienceGainCalculator>(relaxed = true),
    mobLootSpawner = lootSpawner,
    deletionQueue = deletionQueue,
    expSplitter = KillExpSplitter(ConnectionInfoService(), PartyRulesConfig()),
    lootClaims = KillLootClaims(ConnectionInfoService(), WorldRulesConfig(tickRate = 10), PartyRulesConfig()),
    notableKills = mockk<KillReporter>(relaxed = true),
    spill = { x, y -> spilledAt += x to y },
  )

  private fun net.bestia.zone.ecs.core.World.deadBestia(
    owner: Long? = null,
    persistent: Boolean = true
  ) = createEntity { eid ->
    add(eid, Position.fromVec3(Vec3L(1, 2, 3)))
    add(eid, EntityVisual(VisualKind.BESTIA, 7L))
    add(eid, Living)
    add(eid, Dead())
    // Every mob `BestiaEntitySpawner` persists carries this, so a fixture without it was modelling a
    // creature that cannot exist - and the deletion assertion below is about exactly that marker.
    if (persistent) add(eid, Persistent)
    if (owner != null) add(eid, Account(owner))
  }

  @Test
  fun `a wild mob is destroyed and its row queued for deletion`() {
    val world = testWorld()
    val id = world.deadBestia(owner = null)

    sut.update(world, 0f)

    assertFalse(world.isAlive(id))
    assertEquals(listOf(id), deletionQueue.drainAll())
  }

  @Test
  fun `a transient mob is destroyed without queueing a deletion`() {
    val world = testWorld()
    val id = world.deadBestia(persistent = false)

    sut.update(world, 0f)

    assertFalse(world.isAlive(id))
    assertEquals(emptyList<EntityId>(), deletionQueue.drainAll())
  }

  @Test
  fun `a wild mob drops loot`() {
    val world = testWorld()
    world.deadBestia(owner = null)

    sut.update(world, 0f)

    verify { lootSpawner.spawnLoot(any(), 7L, Vec3L(1, 2, 3), loot = null) }
  }

  @Test
  fun `the mob's level caps what its loot rolls`() {
    val world = testWorld()
    val mob = world.deadBestia(owner = null)
    world.add(mob, Level(40))

    sut.update(world, 0f)

    verify { lootSpawner.spawnLoot(any(), 7L, Vec3L(1, 2, 3), loot = null, chanceFactor = 1.0, mobLevel = 40) }
  }

  @Test
  fun `a mob's loot belongs to the account that dealt the most damage`() {
    val world = testWorld()
    val killer = world.createEntity { eid -> add(eid, Account(42L)) }
    val mob = world.deadBestia(owner = null)
    world.add(mob, TakenDamage().apply { addDamage(killer, 10) })

    sut.update(world, 0f)

    verify { lootSpawner.spawnLoot(any(), 7L, Vec3L(1, 2, 3), match { it?.leadAccount == 42L }) }
  }

  @Test
  fun `a body without red blood leaves none on the ground`() {
    // Inside a tick, so the first body is destroyed only after the second was seen.
    val world = testWorld(systems = listOf(sut))
    val blob = world.deadBestia(owner = null)
    world.add(blob, Nature(Element.NORMAL, Size.SMALL, leavesBlood = false))
    val rat = world.deadBestia(owner = null)
    world.add(rat, Nature(Element.NORMAL, Size.SMALL))

    world.tick(0f)

    assertEquals(listOf(1L to 2L), spilledAt)
  }

  @Test
  fun `what a wild boss hunts down leaves nothing to pick up, what a player's boss kills does`() {
    val world = testWorld()
    val boss = world.createEntity { eid -> add(eid, Nature(Element.NORMAL, Size.BIG, boss = true)) }
    val prey = world.deadBestia(owner = null)
    world.add(prey, TakenDamage().apply { addDamage(boss, 10) })

    sut.update(world, 0f)
    verify(exactly = 0) { lootSpawner.spawnLoot(any(), any(), any(), any(), any(), any()) }

    world.add(boss, Account(42L))
    val quarry = world.deadBestia(owner = null)
    world.add(quarry, TakenDamage().apply { addDamage(boss, 10) })

    sut.update(world, 0f)
    verify(exactly = 1) { lootSpawner.spawnLoot(any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `a player-owned body stays in the world`() {
    val world = testWorld()
    val id = world.deadBestia(owner = 42L)

    sut.update(world, 0f)

    assertTrue(world.isAlive(id))
    assertTrue(world.has(id, Dead::class))
    assertTrue(deletionQueue.drainAll().isEmpty())
  }

  @Test
  fun `killing somebody's bestia drops no loot`() {
    val world = testWorld()
    world.deadBestia(owner = 42L)

    sut.update(world, 0f)

    verify(exactly = 0) { lootSpawner.spawnLoot(any(), any(), any(), any()) }
  }

  @Test
  fun `a cut-down war banner drops no loot`() {
    val world = testWorld()
    world.createEntity { eid ->
      add(eid, Position.fromVec3(Vec3L(1, 2, 3)))
      add(eid, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.WAR_BANNER.ordinal.toLong()))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    verify(exactly = 0) { lootSpawner.spawnLoot(any(), any(), any(), any(), any()) }
  }

  @Test
  fun `a death leaves blood where it fell`() {
    val world = testWorld()
    world.deadBestia(owner = null)

    sut.update(world, 0f)

    assertEquals(listOf(1L to 2L), spilledAt)
  }

  /** Ahead of the early return for an owned body, because a player bleeds too. */
  @Test
  fun `a player-owned body bleeds as well`() {
    val world = testWorld()
    world.deadBestia(owner = 42L)

    sut.update(world, 0f)

    assertEquals(listOf(1L to 2L), spilledAt)
  }

  /** A promoted prop has `Health` and a `Position` too, but a felled tree is not a wound. */
  @Test
  fun `a dead prop leaves no blood`() {
    val world = testWorld()
    world.createEntity { eid ->
      add(eid, Position.fromVec3(Vec3L(1, 2, 3)))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertEquals(emptyList(), spilledAt)
  }

  @Test
  fun `a dead construction site leaves no blood`() {
    val world = testWorld()
    world.createEntity { eid ->
      add(eid, Position.fromVec3(Vec3L(1, 2, 3)))
      add(eid, EntityVisual(VisualKind.STRUCTURE, 3L))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertEquals(emptyList(), spilledAt)
  }

  /**
   * **The reason `Dead.bled` exists.** A body lies where it fell for as long as its owner leaves it, and this
   * system runs over it every tick - so without the flag the ground under a corpse would soak deeper for ever.
   */
  @Test
  fun `a body lying there does not bleed again every tick`() {
    val world = testWorld()
    world.deadBestia(owner = 42L)

    repeat(5) { sut.update(world, 0f) }

    assertEquals(1, spilledAt.size)
  }

  @Test
  fun `a kill is reported to observers with the masters who earned it`() {
    val world = testWorld()
    val killer = world.createEntity { eid -> add(eid, Master(1L)) }
    val bystander = world.createEntity { eid -> add(eid, Master(2L)) }
    val mob = world.deadBestia()
    world.add(mob, TakenDamage().apply { addDamage(killer, 10) })

    val heard = mutableListOf<KillFact>()
    val observer = object : KillObserver {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()

      override fun onKill(world: World, kill: KillFact) {
        heard += kill
      }
    }
    val calculator = mockk<ExperienceGainCalculator> {
      every { calculate(any(), any(), any(), any()) } returns mapOf(killer to 10)
    }
    val observed = DeathSystem(
      experienceGainCalculator = calculator,
      mobLootSpawner = lootSpawner,
      deletionQueue = deletionQueue,
      expSplitter = KillExpSplitter(ConnectionInfoService(), PartyRulesConfig()),
      lootClaims = KillLootClaims(ConnectionInfoService(), WorldRulesConfig(tickRate = 10), PartyRulesConfig()),
      notableKills = mockk<KillReporter>(relaxed = true),
      spill = { _, _ -> },
      killObservers = listOf(observer),
    )

    observed.update(world, 0f)

    assertEquals(listOf(KillFact(7L, Vec3L(1, 2, 3), setOf(killer), 1, false, damageShares = mapOf(killer to 1f))), heard)
    assertFalse(bystander in heard.single().creditedMasters)
  }

  @Test
  fun `a kill earned by a master of another node is counted on the place here and left for that node`() {
    val world = testWorld()
    val killer = world.createEntity { eid ->
      add(eid, Master(1L))
      add(eid, Ghost(OTHER_NODE))
    }
    val mob = world.deadBestia()
    world.add(mob, TakenDamage().apply { addDamage(killer, 10) })

    val heardOnThePlace = mutableListOf<KillFact>()
    val heardOnTheMaster = mutableListOf<KillFact>()
    val calculator = mockk<ExperienceGainCalculator> {
      every { calculate(any(), any(), any(), any()) } returns mapOf(killer to 10)
    }
    val observed = DeathSystem(
      experienceGainCalculator = calculator,
      mobLootSpawner = lootSpawner,
      deletionQueue = deletionQueue,
      expSplitter = KillExpSplitter(ConnectionInfoService(), PartyRulesConfig()),
      lootClaims = KillLootClaims(ConnectionInfoService(), WorldRulesConfig(tickRate = 10), PartyRulesConfig()),
      notableKills = mockk<KillReporter>(relaxed = true),
      spill = { _, _ -> },
      killObservers = listOf(observer(heardOnThePlace), observer(heardOnTheMaster, countsOnTheMaster = true)),
    )

    observed.update(world, 0f)

    assertEquals(setOf(killer), heardOnThePlace.single().creditedMasters)
    assertTrue(heardOnTheMaster.isEmpty())
    val owed = world.takeOwed(KillDue::class).single()
    assertEquals(killer to OTHER_NODE, owed.entityId to owed.ownerNodeId)
    assertEquals(7L, owed.due.kill.speciesId)
  }

  private fun observer(heard: MutableList<KillFact>, countsOnTheMaster: Boolean = false): KillObserver {
    return object : KillObserver {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()
      override val countsOnTheMaster = countsOnTheMaster

      override fun onKill(world: World, kill: KillFact) {
        heard += kill
      }
    }
  }

  private companion object {
    const val OTHER_NODE = 32
  }
}
