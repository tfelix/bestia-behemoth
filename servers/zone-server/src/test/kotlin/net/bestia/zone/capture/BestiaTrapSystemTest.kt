package net.bestia.zone.capture

import net.bestia.zone.ecs.core.Ghost
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.spawn.ecs.DenIdentity
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.worldboss.WorldBossLairService
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BestiaTrapSystemTest {

  private val aoi = EntityAOIService()
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val lairs = mockk<WorldBossLairService>(relaxed = true) {
    every { isLair(LAIR_FEATURE_ID) } returns true
  }
  private val catalogue = mockk<BestiaCatalogue> {
    every { byId(SPECIES_ID) } returns species(boss = false)
    every { byId(BOSS_ID) } returns species(boss = true)
  }

  /** Whatever the roll draws; below the chance catches, at or above it breaks free. */
  private var roll = 0.0

  private val random = object : Random() {
    override fun nextDouble(): Double {
      return roll
    }
  }

  private val sut = BestiaTrapSystem(
    entityAOIService = aoi,
    bestiaCatalogue = catalogue,
    captureChanceCalculator = CaptureChanceCalculator(),
    deletionQueue = PersistedEntityDeletionQueue(),
    events = events,
    outMessageProcessor = out,
    skillIds = mockk(relaxed = true),
    statusEffects = statusEffects,
    lairs = lairs,
    freedBosses = mockk { every { isFreed(any(), any()) } returns false },
    fates = mockk(relaxed = true),
    random = random,
  )
  private val world = testWorld(systems = listOf(sut))

  @Test
  fun `a wild bestia stepping on the trap is caught on a good roll`() {
    val trap = trapAt(TRAP_TILE)
    val mob = mobAt(TRAP_TILE)
    roll = 0.0

    world.tick(TICK)

    assertFalse(world.isAlive(trap), "a sprung trap is gone")
    assertFalse(world.isAlive(mob), "the wild creature leaves the world")
    verify { events.publishEvent(BestiaCapturedEvent(ACCOUNT_ID, MASTER_ID, SPECIES_ID, 5, TRAP_TILE) as Any) }
    verify { out.sendToObserversOf(world, mob, BestiaCaptureSMSG(trap, mob, TRAPPER_ID, true)) }
  }

  @Test
  fun `a bestia that breaks free turns on the trapper`() {
    val trap = trapAt(TRAP_TILE)
    val mob = mobAt(TRAP_TILE)
    roll = 0.99

    world.tick(TICK)

    assertFalse(world.isAlive(trap), "a trap is spent either way")
    assertTrue(world.isAlive(mob))
    verify(exactly = 0) { events.publishEvent(any<Any>()) }
    assertEquals(TRAPPER_ID, world.get(mob, TakenDamage::class)?.mostRecentAttacker(withinMs = 1_000))
    verify { statusEffects.applyEffect(world, mob, StatusEffectId.TRAP_WARY, 1) }
  }

  @Test
  fun `a caught lair boss defeats its lair`() {
    trapAt(TRAP_TILE)
    val boss = mobAt(TRAP_TILE, speciesId = BOSS_ID)
    world.add(boss, DenMember(DenIdentity(LAIR_FEATURE_ID, worldId = 1, worldVersion = 1)))
    roll = 0.0

    world.tick(TICK)

    verify { lairs.defeatedByPlayers(world, LAIR_FEATURE_ID, ACCOUNT_ID, any(), caught = true) }
    verify { events.publishEvent(BestiaCapturedEvent(ACCOUNT_ID, MASTER_ID, BOSS_ID, 5, TRAP_TILE, false) as Any) }
  }

  @Test
  fun `a creature caught from an ordinary den is replaced by the den`() {
    trapAt(TRAP_TILE)
    val mob = mobAt(TRAP_TILE)
    world.add(mob, DenMember(DenIdentity(featureId = 5, worldId = 1, worldVersion = 1)))
    roll = 0.0

    world.tick(TICK)

    verify(exactly = 0) { lairs.defeatedByPlayers(any(), any(), any(), any(), any()) }
    verify { events.publishEvent(BestiaCapturedEvent(ACCOUNT_ID, MASTER_ID, SPECIES_ID, 5, TRAP_TILE, true) as Any) }
  }

  @Test
  fun `a trap does not spring for the copy of another node's bestia`() {
    val trap = trapAt(TRAP_TILE)
    val ghost = mobAt(TRAP_TILE)
    world.add(ghost, Ghost(ownerNodeId = 2))
    roll = 0.0

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
    assertTrue(world.isAlive(ghost))
    verify(exactly = 0) { events.publishEvent(any<Any>()) }
  }

  @Test
  fun `a wary bestia walks over it`() {
    val trap = trapAt(TRAP_TILE)
    val mob = mobAt(TRAP_TILE)
    world.add(mob, StatusEffects(mutableListOf(ActiveStatusEffect(StatusEffectId.TRAP_WARY.id, 1, 30f))))

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
  }

  @Test
  fun `no trap holds a corrupted bestia`() {
    val trap = trapAt(TRAP_TILE)
    val mob = mobAt(TRAP_TILE)
    world.add(mob, StatusEffects(mutableListOf(ActiveStatusEffect(StatusEffectId.CORRUPTED.id, 1, Float.POSITIVE_INFINITY))))

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
    assertTrue(world.isAlive(mob))
  }

  @Test
  fun `no trap holds the Destroyer`() {
    val trap = trapAt(TRAP_TILE)
    val mob = mobAt(TRAP_TILE)
    world.add(mob, StatusEffects(mutableListOf(ActiveStatusEffect(StatusEffectId.DESTROYER.id, 1, Float.POSITIVE_INFINITY))))

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
    assertTrue(world.isAlive(mob))
  }

  @Test
  fun `a boss breaks free from a roll that catches anything else`() {
    trapAt(TRAP_TILE)
    val boss = mobAt(TRAP_TILE, speciesId = BOSS_ID)
    roll = 0.02

    world.tick(TICK)

    assertTrue(world.isAlive(boss), "a full-health boss in a Bestia Trap has 60% x 0.03 = 1.8%")
  }

  @Test
  fun `an owned bestia walks over it`() {
    val trap = trapAt(TRAP_TILE)
    mobAt(TRAP_TILE, owned = true)

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
  }

  @Test
  fun `a dead bestia does not spring it`() {
    val trap = trapAt(TRAP_TILE)
    mobAt(TRAP_TILE, dead = true)

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
  }

  @Test
  fun `a bestia on the next tile does not spring it`() {
    val trap = trapAt(TRAP_TILE)
    mobAt(Vec3L(TRAP_TILE.x + 1, TRAP_TILE.y, TRAP_TILE.z))

    world.tick(TICK)

    assertTrue(world.isAlive(trap))
  }

  @Test
  fun `a trap nothing steps on falls apart`() {
    val trap = trapAt(TRAP_TILE)

    world.tick(BestiaTrap.LIFETIME_SECONDS + 1f)

    assertFalse(world.isAlive(trap))
  }

  private fun trapAt(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, BestiaTrap(ACCOUNT_ID, MASTER_ID, TRAPPER_ID, TrapTier.BESTIA_TRAP))
    }
  }

  /** The AOI index is fed by ZoneEngine's dirty-position pass, which no test world runs. */
  private fun mobAt(at: Vec3L, owned: Boolean = false, dead: Boolean = false, speciesId: Long = SPECIES_ID): EntityId {
    val id = world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, EntityVisual(VisualKind.BESTIA, speciesId))
      add(id, Health(current = 100, max = 100))
      if (owned) add(id, Account(ACCOUNT_ID))
      if (dead) add(id, Dead())
    }
    aoi.setEntityPosition(id, at)

    return id
  }

  private fun species(boss: Boolean): Bestia {
    return mockk<Bestia> {
      every { referenceLevel } returns 5
      every { this@mockk.boss } returns boss
      every { worldBoss } returns false
    }
  }

  private companion object {
    val TRAP_TILE = Vec3L(50, 50, 10)
    const val SPECIES_ID = 1L
    const val BOSS_ID = 2L
    const val LAIR_FEATURE_ID = 40L
    const val ACCOUNT_ID = 3L
    const val MASTER_ID = 7L
    const val TRAPPER_ID = 999L
    const val TICK = 0.05f
  }
}
