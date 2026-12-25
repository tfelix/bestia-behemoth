package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.config.WorldRulesConfig
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.StatusEffectDefinition
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectPolarity
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.battle.status.scripts.Burning
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.geometry.Vec3L
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import net.bestia.zone.entity.ecs.Dead

/** What dying costs a player, and that it costs it exactly once. */
class PlayerDeathSystemTest {

  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val burning = StatusEffectDefinition(
    StatusEffectId.BURNING.id, "BURNING", isSyncedToClient = true, script = "Burning", polarity = StatusEffectPolarity.DEBUFF
  )
  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().apply { load(listOf(burning)) },
    StatusEffectScriptRegistry(listOf(Burning(mockk(relaxed = true), mockk(relaxed = true)))),
  )
  private val sut = PlayerDeathSystem(WorldRulesConfig(tickRate = 10), events, statusEffects)

  @Test
  fun `a dead player forfeits one percent of its current exp`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Account(1L))
      add(eid, Exp(1000, 5000))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertEquals(990, world.get(id, Exp::class)?.value)
  }

  @Test
  fun `a master wearing Ashen Rebirth keeps all of its exp`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Account(1L))
      add(eid, Exp(1000, 5000))
      add(eid, CombatStats(CombatValues.OBJECT_BASELINE.copy(keepsExpOnDeath = true)))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertEquals(1000, world.get(id, Exp::class)?.value)
  }

  @Test
  fun `the penalty is charged once however long the body lies there`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Account(1L))
      add(eid, Exp(1000, 5000))
      add(eid, Dead())
    }

    repeat(5) { sut.update(world, 0f) }

    assertEquals(990, world.get(id, Exp::class)?.value)
  }

  /** Floored rather than rounded, so an almost-empty bar cannot be driven negative. */
  @Test
  fun `an almost empty exp bar forfeits nothing`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Account(1L))
      add(eid, Exp(50, 5000))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertEquals(50, world.get(id, Exp::class)?.value)
  }

  @Test
  fun `a dead body stops burning, so it does not die again where it gets up`() {
    val world = testWorld(systems = listOf(sut))
    val id = world.createEntity { eid -> add(eid, Account(1L)) }
    statusEffects.applyEffect(world, id, StatusEffectId.BURNING.id, level = 1)
    world.add(id, Dead())

    repeat(2) { world.tick(0.1f) }

    assertEquals(false, world.get(id, StatusEffects::class)?.hasEffect(StatusEffectId.BURNING.id))
  }

  @Test
  fun `the body stops walking where it fell`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Account(1L))
      add(eid, Exp(100, 5000))
      add(eid, Path(mutableListOf(Vec3L(1, 0, 0))))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertFalse(world.has(id, Path::class))
  }

  @Test
  fun `a bestia's death is announced once, with its owner`() {
    val world = testWorld()
    world.createEntity { eid ->
      add(eid, Account(1L))
      add(eid, OwnedBestia(masterId = 7L, playerBestiaId = 11L))
      add(eid, Exp(100, 5000))
      add(eid, Dead())
    }

    repeat(3) { sut.update(world, 0f) }

    verify(exactly = 1) {
      events.publishEvent(match<OwnedBestiaDiedEvent> { it.accountId == 1L && it.masterId == 7L && it.playerBestiaId == 11L })
    }
  }

  /** A wild mob is DeathSystem's business; this stage must not touch anything without an owner. */
  @Test
  fun `an unowned corpse is left alone`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Exp(1000, 5000))
      add(eid, Dead())
    }

    sut.update(world, 0f)

    assertEquals(1000, world.get(id, Exp::class)?.value)
  }
}
