package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.ecs.skill.Channel
import net.bestia.zone.battle.ecs.skill.Casting
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.Size
import net.bestia.zone.battle.BattleContextFactory
import net.bestia.zone.battle.FixedRandom
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.battle.attack.AttackStrategyFactory
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.battle.ecs.attack.AttackSystem
import net.bestia.zone.battle.ecs.attack.AttackTarget
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.BattleContextFixture
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PropPromotionService
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.identity.ecs.OwnedBestia

/** Death tagging, that a body already on the ground is not killed a second time, and that no reported hit is lost. */
class ReceivedDamageSystemTest {

  private val sut = ReceivedDamageSystem()

  /**
   * The second swing is staged on the tick that drains the first, so it reaches a component that is still
   * there but already drained. The client is told about both, so both must come off [Health].
   */
  @Test
  fun `a hit staged on the tick the previous one is drained still lands`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val attacks = AttackExecutionService(
      BattleContextFactory(PropPromotionService(mockk(relaxed = true))),
      AttackStrategyFactory(LineOfSightService(), FixedRandom(0f)),
      messages,
      BasicAttackResolver(mockk(relaxed = true)),
      mockk(relaxed = true)
    )
    val world = testWorld(systems = listOf(AttackSystem(attacks), sut))
    val target = world.spawnFighter(at = Vec3L(1, 0, 0))
    val first = world.spawnFighter(at = Vec3L(0, 0, 0))
    val second = world.spawnFighter(at = Vec3L(2, 0, 0))

    world.add(first, AttackTarget(target))
    world.tick(TICK)
    world.add(second, AttackTarget(target))
    // Well inside the attack delay, so each attacker swings exactly once.
    repeat(5) { world.tick(TICK) }

    val reported = mutableListOf<DamageEntitySMSG>()
    verify { messages.sendToObserversOf(any(), target, capture(reported)) }
    assertEquals(2, reported.size)
    assertTrue(reported.all { it.damage > 0 })
    assertEquals(FULL_HEALTH - reported.sumOf { it.damage }, world.getOrThrow(target, Health::class).current)
  }

  @Test
  fun `dropping to zero hit points tags the entity dead`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Health(current = 10, max = 100))
      add(eid, IncomingDamage().also { it.add(10, sourceEntity = 99L) })
    }

    sut.update(world, 0f)
    world.tick(0f)

    assertTrue(world.has(id, Dead::class))
  }

  /**
   * A player body lies at 0 HP with its Dead component until it respawns. `World.add` overwrites, so
   * a second drain replacing that component would wipe the flag saying this death has already cost
   * its owner EXP - and PlayerDeathSystem would charge them again.
   */
  @Test
  fun `damage landing on a body already down leaves its death untouched`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Health(current = 10, max = 100))
      add(eid, IncomingDamage().also { it.add(10, sourceEntity = 99L) })
    }

    sut.update(world, 0f)
    world.tick(0f)

    val firstDeath = world.get(id, Dead::class)
    firstDeath?.resolved = true

    world.add(id, IncomingDamage().also { it.add(5, sourceEntity = 99L) })
    sut.update(world, 0f)
    world.tick(0f)

    assertSame(firstDeath, world.get(id, Dead::class))
    assertTrue(world.get(id, Dead::class)?.resolved == true, "the death was re-charged")
  }

  @Test
  fun `a survivor is not tagged dead`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Health(current = 10, max = 100))
      add(eid, IncomingDamage().also { it.add(3, sourceEntity = 99L) })
    }

    sut.update(world, 0f)
    world.tick(0f)

    assertFalse(world.has(id, Dead::class))
  }

  @Test
  fun `a lethal blow leaves 1 HP when something lets the entity live through it, and only then`() {
    var spared = 0
    val unbreakable = object : DamageReactions by DamageReactions.NONE {
      override fun survivesLethalDamage(world: World, targetId: EntityId): Boolean {
        return spared++ == 0
      }
    }
    val sut = ReceivedDamageSystem(reactions = unbreakable)
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Health(current = 10, max = 100))
      add(eid, IncomingDamage().also { it.add(25, sourceEntity = 99L) })
    }

    sut.update(world, 0f)
    world.tick(0f)
    assertEquals(1, world.getOrThrow(id, Health::class).current)
    assertFalse(world.has(id, Dead::class))

    world.add(id, IncomingDamage().also { it.add(25, sourceEntity = 99L) })
    sut.update(world, 0f)
    world.tick(0f)
    assertTrue(world.has(id, Dead::class), "spared once only")
  }

  @Test
  fun `an owned bestia is lost for good only when the blow overkills it by its maximum HP`() {
    val sut = ReceivedDamageSystem(bestiaOverkill = BestiaOverkill(WorldRulesConfig(tickRate = 20)))
    // Inside a tick, so the deferred removal of each drained hit waits until every entity has been seen.
    val world = testWorld(systems = listOf(sut))
    val barelyKilled = world.ownedBestiaTaking(damage = 109, current = 10, max = 100)
    val overkilled = world.ownedBestiaTaking(damage = 110, current = 10, max = 100)
    val wild = world.createEntity { eid ->
      add(eid, Health(current = 10, max = 100))
      add(eid, IncomingDamage().also { it.add(500, sourceEntity = 99L) })
    }

    world.tick(0f)

    assertFalse(world.getOrThrow(barelyKilled, Dead::class).lostForGood)
    assertTrue(world.getOrThrow(overkilled, Dead::class).lostForGood)
    assertFalse(world.getOrThrow(wild, Dead::class).lostForGood)
  }

  @Test
  fun `a wild bestia dies violently by a critical killing blow or by half its maximum HP too much`() {
    val sut = ReceivedDamageSystem(bestiaOverkill = BestiaOverkill(WorldRulesConfig(tickRate = 20)))
    val world = testWorld(systems = listOf(sut))
    val killed = world.wildBestiaTaking(hit(59))
    val overkilled = world.wildBestiaTaking(hit(60))
    val killedByCrit = world.wildBestiaTaking(hit(4), hit(6, critical = true))
    val critBefore = world.wildBestiaTaking(hit(4, critical = true), hit(6))

    world.tick(0f)

    assertFalse(world.getOrThrow(killed, Dead::class).violent)
    assertTrue(world.getOrThrow(overkilled, Dead::class).violent)
    assertTrue(world.getOrThrow(killedByCrit, Dead::class).violent)
    assertFalse(world.getOrThrow(critBefore, Dead::class).violent, "the crit did not kill it")
  }

  @Test
  fun `an owned bestia dies violently only when it is lost for good`() {
    val sut = ReceivedDamageSystem(bestiaOverkill = BestiaOverkill(WorldRulesConfig(tickRate = 20)))
    val world = testWorld(systems = listOf(sut))
    val fallen = world.ownedBestiaTaking(damage = 109, current = 10, max = 100)
    world.getOrThrow(fallen, IncomingDamage::class).add(1, sourceEntity = 99L, critical = true)
    val lying = world.ownedBestiaTaking(damage = 0, current = 10, max = 100)
    world.getOrThrow(lying, IncomingDamage::class).add(20, sourceEntity = 99L, critical = true)

    world.tick(0f)

    assertTrue(world.getOrThrow(fallen, Dead::class).violent)
    assertFalse(world.getOrThrow(lying, Dead::class).violent, "its body stays and has to be whole")
  }

  private fun hit(amount: Int, critical: Boolean = false): IncomingDamage.DamageAmount {
    return IncomingDamage.DamageAmount(amount, sourceEntityId = 99L, critical = critical)
  }

  /** One with 10 of 100 HP left. */
  private fun World.wildBestiaTaking(vararg hits: IncomingDamage.DamageAmount): EntityId {
    return createEntity { id ->
      add(id, Health(current = 10, max = 100))
      add(id, IncomingDamage().also { it.amounts.addAll(hits) })
    }
  }

  @Test
  fun `a bestia that lives through the blow is never overkilled`() {
    val lastStand = object : DamageReactions by DamageReactions.NONE {
      override fun survivesLethalDamage(world: World, targetId: EntityId): Boolean {
        return true
      }
    }
    val sut = ReceivedDamageSystem(reactions = lastStand, bestiaOverkill = BestiaOverkill(WorldRulesConfig(tickRate = 20)))
    val world = testWorld()
    val bestia = world.ownedBestiaTaking(damage = 1000, current = 10, max = 100)

    sut.update(world, 0f)
    world.tick(0f)

    assertFalse(world.has(bestia, Dead::class))
  }

  @Test
  fun `a hit breaks off a cast and a channel, but not a boss's`() {
    val world = testWorld(systems = listOf(sut))
    val caster = world.casterTaking(damage = 3)
    val boss = world.casterTaking(damage = 3, isBoss = true)

    world.tick(0f)

    assertFalse(world.has(caster, Casting::class))
    assertFalse(world.has(caster, Channel::class))
    assertTrue(world.has(boss, Casting::class))
    assertTrue(world.has(boss, Channel::class))
    assertEquals(7, world.getOrThrow(boss, Health::class).current, "it is hurt all the same")
  }

  @Test
  fun `the killing blow ends every cast, a boss's and an unshakable caster's too`() {
    val world = testWorld(systems = listOf(sut))
    val boss = world.casterTaking(damage = 10, isBoss = true)
    val focused = world.casterTaking(damage = 10)
    world.add(focused, CombatStats(CombatValues.OBJECT_BASELINE.copy(castInterruptResistance = 100)))

    world.tick(0f)

    for (id in listOf(boss, focused)) {
      assertTrue(world.has(id, Dead::class))
      assertFalse(world.has(id, Casting::class))
      assertFalse(world.has(id, Channel::class))
    }
  }

  private fun World.casterTaking(damage: Int, isBoss: Boolean = false): EntityId {
    return createEntity { id ->
      add(id, Health(current = 10, max = 100))
      add(id, Nature(Element.NORMAL, Size.MEDIUM, boss = isBoss))
      add(id, Casting(skillId = 1L, skillLevel = 1, targetEntityId = id, targetPosition = null, totalSeconds = 2f))
      add(id, Channel(1L, 1, targetEntityId = id, targetPosition = null, intervalSeconds = 1f, totalSeconds = 4f))
      add(id, IncomingDamage().also { it.add(damage, sourceEntity = 99L) })
    }
  }

  @Test
  fun `a hit stands a sitting entity up`() {
    val world = testWorld()
    val id = world.createEntity { eid ->
      add(eid, Health(current = 10, max = 100))
      add(eid, Animation().also { it.startEmote(Animation.AnimationKind.SIT) })
      add(eid, IncomingDamage().also { it.add(3, sourceEntity = 99L) })
    }

    sut.update(world, 0f)

    assertEquals(Animation.AnimationKind.IDLE, world.getOrThrow(id, Animation::class).currentAnimation)
  }

  private fun World.ownedBestiaTaking(damage: Int, current: Int, max: Int): EntityId {
    return createEntity { eid ->
      add(eid, Health(current = current, max = max))
      add(eid, OwnedBestia(masterId = 1L, playerBestiaId = eid))
      add(eid, IncomingDamage().also { it.add(damage, sourceEntity = 99L) })
    }
  }

  private fun World.spawnFighter(at: Vec3L): EntityId {
    return createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Health(FULL_HEALTH, FULL_HEALTH))
      add(id, BattleContextFixture.combatStats())
    }
  }

  private companion object {
    const val FULL_HEALTH = 1000

    /** The production tick rate, `world.tick-rate: 20`. */
    const val TICK = 0.05f
  }
}
