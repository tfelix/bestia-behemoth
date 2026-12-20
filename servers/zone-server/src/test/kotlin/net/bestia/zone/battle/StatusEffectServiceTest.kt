package net.bestia.zone.battle

import net.bestia.zone.battle.status.RemovalReason
import io.mockk.mockk
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.damage.HitKind
import net.bestia.zone.battle.damage.HitReach
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.HarmShield
import net.bestia.zone.battle.status.StatusEffectDefinition
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectPolarity
import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.battle.status.scripts.Warded
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatusEffectServiceTest {

  /** Registered by simple class name; what it does to values does not matter here. */
  private class Lingering : StatusEffectScript {
    override fun durationSeconds(level: Int): Double {
      return 10.0
    }
  }

  private val world = testWorld()

  private val service = StatusEffectService(
    StatusEffectDefinitionRegistry().apply {
      load(
        listOf(
          definition(HARM, StatusEffectPolarity.DEBUFF),
          definition(HELP, StatusEffectPolarity.BUFF),
        )
      )
    },
    StatusEffectScriptRegistry(listOf(Lingering()))
  )

  @Test
  fun `a harmful effect from a player does not reach a warded player`() {
    val warded = player(shield = HarmShield.PLAYERS)

    assertFalse(service.applyEffect(world, warded, HARM, level = 1, sourceEntityId = player()))
    assertFalse(world.getOrThrow(warded, StatusEffects::class).hasEffect(HARM))
  }

  @Test
  fun `an effect for the copy of another node's entity is left for that node, and so is its removal`() {
    val source = world.createEntity { }
    val ghost = world.createEntity { id ->
      add(id, Ghost(ownerNodeId = 32))
      add(id, StatusEffects())
    }

    assertTrue(service.applyEffect(world, ghost, HELP, level = 2, sourceEntityId = source))

    assertFalse(world.getOrThrow(ghost, StatusEffects::class).hasEffect(HELP))
    val apply = world.takeOwed(StatusDue::class).single()
    assertEquals(ghost to 32, apply.entityId to apply.ownerNodeId)

    // What the owner then does with it, here on an entity of this node.
    val entity = world.createEntity { }
    val owed = OwedStatus(service, mockk(relaxed = true))
    owed.give(world, entity, OwedStatus.encode(apply.due))
    assertTrue(world.getOrThrow(entity, StatusEffects::class).hasEffect(HELP))

    // The copy shows the effect with its next image; only then can something here take it off.
    service.applyEffect(world, entity, HELP, level = 2)
    world.add(ghost, world.getOrThrow(entity, StatusEffects::class))
    assertTrue(service.removeEffect(world, ghost, HELP, RemovalReason.DISPELLED))
    val remove = world.takeOwed(StatusDue::class).single()
    owed.give(world, entity, OwedStatus.encode(remove.due))

    assertFalse(world.getOrThrow(entity, StatusEffects::class).hasEffect(HELP))
  }

  @Test
  fun `a helpful one does`() {
    val warded = player(shield = HarmShield.PLAYERS)

    assertTrue(service.applyEffect(world, warded, HELP, level = 1, sourceEntityId = player()))
  }

  @Test
  fun `and a mob's harmful effect still lands`() {
    val warded = player(shield = HarmShield.PLAYERS)
    val mob = world.createEntity { }

    assertTrue(service.applyEffect(world, warded, HARM, level = 1, sourceEntityId = mob))
  }

  @Test
  fun `a player may drop a buff but not a debuff`() {
    val bearer = player()
    service.applyEffect(world, bearer, HELP, level = 1, sourceEntityId = bearer)
    service.applyEffect(world, bearer, HARM, level = 1, sourceEntityId = world.createEntity { })

    assertTrue(service.cancelByBearer(world, bearer, HELP))
    assertFalse(service.cancelByBearer(world, bearer, HARM), "a debuff is not the bearer's to end")
    assertTrue(world.getOrThrow(bearer, StatusEffects::class).hasEffect(HARM))
  }

  @Test
  fun `a player may not drop a ward`() {
    val ward = StatusEffectDefinition(
      id = StatusEffectId.WARDED.id, identifier = "WARDED", isSyncedToClient = true, script = "Warded",
      polarity = StatusEffectPolarity.BUFF
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(ward)) },
      StatusEffectScriptRegistry(listOf(Warded()))
    )
    val bearer = player()
    service.applyEffect(world, bearer, StatusEffectId.WARDED.id, level = 1)

    assertFalse(service.cancelByBearer(world, bearer, StatusEffectId.WARDED.id))
    assertTrue(world.getOrThrow(bearer, StatusEffects::class).hasEffect(StatusEffectId.WARDED.id))
  }

  @Test
  fun `an immunity a buff grants turns a debuff away like a species' own`() {
    val juggernaut = player()
    world.add(juggernaut, CombatStats(CombatValues.OBJECT_BASELINE.copy(statusImmunities = setOf(StatusEffectId.SWIFTNESS))))
    val stunLike = StatusEffectDefinition(
      id = StatusEffectId.SWIFTNESS.id, identifier = "SWIFTNESS", isSyncedToClient = true, script = "Lingering",
      polarity = StatusEffectPolarity.DEBUFF
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(stunLike)) },
      StatusEffectScriptRegistry(listOf(Lingering()))
    )

    assertFalse(service.applyEffect(world, juggernaut, StatusEffectId.SWIFTNESS.id, level = 1))
  }

  @Test
  fun `a wearer immune to every debuff still pays the fatigue of its own Enrage`() {
    val wyrmArmored = player()
    world.add(wyrmArmored, CombatStats(CombatValues.OBJECT_BASELINE.copy(immuneToDebuffs = true)))
    val fatigue = StatusEffectDefinition(
      id = StatusEffectId.FATIGUE.id, identifier = "FATIGUE", isSyncedToClient = true, script = "Lingering",
      polarity = StatusEffectPolarity.DEBUFF
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(definition(HARM, StatusEffectPolarity.DEBUFF), fatigue)) },
      StatusEffectScriptRegistry(listOf(Lingering()))
    )

    assertFalse(service.applyEffect(world, wyrmArmored, HARM, level = 1, sourceEntityId = world.createEntity { }))
    assertTrue(service.applyEffect(world, wyrmArmored, StatusEffectId.FATIGUE.id, level = 1))
  }

  @Test
  fun `Ashen Rebirth spares a Bestia one lethal blow, but not its master`() {
    val spent = StatusEffectDefinition(
      id = StatusEffectId.UNBREAKABLE_SPENT.id, identifier = "UNBREAKABLE_SPENT", isSyncedToClient = true,
      script = "Lingering", polarity = StatusEffectPolarity.NEUTRAL
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(spent)) },
      StatusEffectScriptRegistry(listOf(Lingering()))
    )
    val phoenixValues = CombatValues.OBJECT_BASELINE.copy(bestiaLastStandCooldownSeconds = 3600)
    val bestia = world.createEntity { id ->
      add(id, OwnedBestia(masterId = 1L, playerBestiaId = 1L))
      add(id, CombatStats(phoenixValues))
    }
    val master = player()
    world.add(master, CombatStats(phoenixValues))

    assertTrue(service.survivesLethalDamage(world, bestia))
    assertFalse(service.survivesLethalDamage(world, bestia))
    assertFalse(service.survivesLethalDamage(world, master))
  }

  @Test
  fun `a tidewall swallows the first blow of its window, then the next lands`() {
    val spent = StatusEffectDefinition(
      id = StatusEffectId.TIDEWALL_SPENT.id, identifier = "TIDEWALL_SPENT", isSyncedToClient = true,
      script = "Lingering", polarity = StatusEffectPolarity.NEUTRAL
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(spent)) },
      StatusEffectScriptRegistry(listOf(Lingering()))
    )
    val wall = player()
    world.add(wall, CombatStats(CombatValues.OBJECT_BASELINE.copy(firstHitAbsorbSeconds = 10)))
    val blow = IncomingDamage.DamageAmount(40, world.createEntity { }, HitKind.physical(HitReach.MELEE))

    assertEquals(0, service.onDamageTaken(world, wall, blow))
    assertEquals(40, service.onDamageTaken(world, wall, blow))
  }

  @Test
  fun `a trophy plate hits a melee attacker with a quarter of its blow`() {
    val plate = player()
    world.add(plate, CombatStats(CombatValues.OBJECT_BASELINE.copy(meleeReflectPercent = 25)))
    val attacker = world.createEntity { }

    assertEquals(40, service.onDamageTaken(world, plate, IncomingDamage.DamageAmount(40, attacker, HitKind.physical(HitReach.MELEE))))
    service.onDamageTaken(world, plate, IncomingDamage.DamageAmount(40, attacker, HitKind.magic()))

    assertEquals(10, world.get(attacker, IncomingDamage::class)?.total())
  }

  @Test
  fun `Unbreakable spares one lethal blow, then not again until its marker runs out`() {
    val spent = StatusEffectDefinition(
      id = StatusEffectId.UNBREAKABLE_SPENT.id, identifier = "UNBREAKABLE_SPENT", isSyncedToClient = true,
      script = "Lingering", polarity = StatusEffectPolarity.NEUTRAL
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(spent)) },
      StatusEffectScriptRegistry(listOf(Lingering()))
    )
    val brawler = player()
    world.add(brawler, CombatStats(CombatValues.OBJECT_BASELINE.copy(lastStandCooldownSeconds = 360)))
    val plain = player()

    assertTrue(service.survivesLethalDamage(world, brawler))
    assertFalse(service.survivesLethalDamage(world, brawler), "the cooldown runs")
    assertFalse(service.survivesLethalDamage(world, plain), "no Unbreakable")
    val marker = world.getOrThrow(brawler, StatusEffects::class).activeEffects.single { it.definitionId == spent.id }
    assertEquals(360f, marker.remainingSeconds)
  }

  @Test
  fun `Unbreakable Lv 2 halves a stun while its bearer is above half its HP`() {
    val stun = StatusEffectDefinition(
      id = StatusEffectId.STUN.id, identifier = "STUN", isSyncedToClient = true, script = "Lingering",
      polarity = StatusEffectPolarity.DEBUFF
    )
    val service = StatusEffectService(
      StatusEffectDefinitionRegistry().apply { load(listOf(stun)) },
      StatusEffectScriptRegistry(listOf(Lingering()))
    )
    fun brawler(health: Int) = player().also { id ->
      world.add(id, CombatStats(CombatValues.OBJECT_BASELINE.copy(halvesStunAndKnockback = true)))
      world.add(id, Health(current = health, max = 100))
    }
    val steady = brawler(health = 51)
    val hurt = brawler(health = 50)

    service.applyEffect(world, steady, stun.id, level = 1, durationSeconds = 4.0)
    service.applyEffect(world, hurt, stun.id, level = 1, durationSeconds = 4.0)

    assertEquals(2f, stunOn(steady)?.remainingSeconds)
    assertEquals(4f, stunOn(hurt)?.remainingSeconds)
  }

  @Test
  fun `a refresh that brings a new amount recalculates the bearer, as a stronger Bard's song does`() {
    val friend = player()
    service.applyEffect(world, friend, HELP, level = 1, amount = 100)
    world.remove(friend, IsStatusValueDirty::class)

    service.applyEffect(world, friend, HELP, level = 1, amount = 100)
    assertFalse(world.has(friend, IsStatusValueDirty::class), "the same song again changes nothing")

    service.applyEffect(world, friend, HELP, level = 1, amount = 130)
    assertTrue(world.has(friend, IsStatusValueDirty::class))
    assertEquals(130, world.getOrThrow(friend, StatusEffects::class).activeEffects.single { it.definitionId == HELP }.amount)
  }

  private fun stunOn(id: EntityId): ActiveStatusEffect? {
    return world.getOrThrow(id, StatusEffects::class).activeEffects.firstOrNull { it.definitionId == StatusEffectId.STUN.id }
  }

  private fun player(shield: HarmShield? = null): EntityId {
    val effect = ActiveStatusEffect(definitionId = 99L, level = 1, remainingSeconds = 10f, shield = shield)

    return world.createEntity { id ->
      add(id, Account(accountId = id))
      add(id, StatusEffects(mutableListOf(effect)))
    }
  }

  private fun definition(id: Long, polarity: StatusEffectPolarity): StatusEffectDefinition {
    return StatusEffectDefinition(
      id = id, identifier = "TEST_$id", isSyncedToClient = true, script = "Lingering", polarity = polarity
    )
  }

  private companion object {
    const val HARM = 1L
    const val HELP = 2L
  }
}
