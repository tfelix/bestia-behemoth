package net.bestia.zone.battle.ecs.effects

import net.bestia.zone.item.ecs.itemTemplatesOf
import net.bestia.zone.battle.status.CombatValuesPool
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.item.essence.essenceStatsOf
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.battle.passive.PassiveSkillScript
import net.bestia.zone.battle.passive.PassiveSkillScriptRegistry
import net.bestia.zone.battle.status.RegenModifier
import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectDefinition
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectScript
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.battle.status.StatusEffectTickContext
import net.bestia.zone.battle.status.ConditionValueCalculator
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.status.BaseStatusValues
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.ecs.status.FormulaDrivenVitals
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.RegenerationModifiers
import net.bestia.zone.battle.ecs.status.StatusValues
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.SkillId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.EquipmentSlots
import net.bestia.zone.item.equip.script.EquipmentScript
import net.bestia.zone.item.equip.EquipmentStatusContributor
import net.bestia.zone.item.equip.script.EquipmentScriptRegistry
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStats
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.enchant.itemEnchantmentScriptsOf

/**
 * Exercises [StatusEffectDurationSystem] and [StatusValueRecalcSystem] wired together against a
 * real [World], the same way [net.bestia.zone.engine.EcsConfiguration] wires them in production
 * (minus Spring) - to verify the cross-system, recalc-from-scratch behavior, not just each
 * component in isolation.
 */
class StatusEffectSystemsIntegrationTest {

  /** A stand-in [StatusEffectScript] for a flat speed multiplier, registered by simple class name. */
  private class SpeedBuffScript(
    override val stackBehavior: StackBehavior = StackBehavior.REFRESH_DURATION,
    private val speedMultiplier: Float = 1.5f,
    private val duration: Double = 1.0
  ) : StatusEffectScript {
    override fun durationSeconds(level: Int): Double = duration
    override fun apply(
      world: World,
      entityId: EntityId,
      context: StatusValueRecalcContext,
      level: Int,
      sourceEntityId: EntityId?
    ) {
      context.speed *= speedMultiplier
    }
  }

  /** A stand-in [EquipmentScript] for a flat agility bonus, registered by simple class name. */
  private class AgilityBootsScript(
    private val agilityBonus: Int = 5
  ) : EquipmentScript {
    override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
      context.agility += agilityBonus
    }
  }

  /** A stand-in [StatusEffectScript] for a flat vitality bonus, registered by simple class name. */
  private class VitalityBuffScript(
    override val stackBehavior: StackBehavior = StackBehavior.REFRESH_DURATION,
    private val vitalityBonus: Int = 20,
    private val duration: Double = 1.0
  ) : StatusEffectScript {
    override fun durationSeconds(level: Int): Double = duration
    override fun apply(
      world: World,
      entityId: EntityId,
      context: StatusValueRecalcContext,
      level: Int,
      sourceEntityId: EntityId?
    ) {
      context.vitality += vitalityBonus
    }
  }

  private val speedEffect = StatusEffectDefinition(
    id = 1L,
    identifier = "TEST_SPEED_BUFF",
    isSyncedToClient = true,
    script = "SpeedBuffScript"
  )

  private val vitalityEffect = StatusEffectDefinition(
    id = 2L,
    identifier = "TEST_VIT_BUFF",
    isSyncedToClient = true,
    script = "VitalityBuffScript"
  )

  private val regenEffect = StatusEffectDefinition(
    id = 3L,
    identifier = "TEST_REGEN_BUFF",
    isSyncedToClient = true,
    script = "RegenBuffScript"
  )

  /** A stand-in [StatusEffectScript] granting a flat-and-percentage HP regeneration bonus. */
  private class RegenBuffScript(
    override val stackBehavior: StackBehavior = StackBehavior.REFRESH_DURATION,
    private val duration: Double = 1.0
  ) : StatusEffectScript {
    override fun durationSeconds(level: Int): Double = duration
    override fun apply(
      world: World,
      entityId: EntityId,
      context: StatusValueRecalcContext,
      level: Int,
      sourceEntityId: EntityId?
    ) {
      context.addHpRegen(percent = 30)
    }
  }

  /** A stand-in [StatusEffectScript] that acts every two seconds and counts how often it did. */
  private class PulseScript : StatusEffectScript {
    val pulsedHosts = mutableListOf<EntityId>()

    override val tickIntervalSeconds: Float = 2f

    override fun durationSeconds(level: Int): Double {
      return Double.POSITIVE_INFINITY
    }

    override fun onTick(context: StatusEffectTickContext) {
      pulsedHosts.add(context.hostId)
    }
  }

  private val pulseEffect = StatusEffectDefinition(
    id = 4L,
    identifier = "TEST_PULSE",
    isSyncedToClient = false,
    script = "PulseScript"
  )

  /** A stand-in [EquipmentScript] granting a flat HP regeneration bonus. */
  private class RegenRingScript : EquipmentScript {
    override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
      context.addHpRegen(flat = 2)
    }
  }

  /** A stand-in [PassiveSkillScript] in the shape of the real `Meditation`. */
  private class TestPassiveScript : PassiveSkillScript {
    override val skill = SkillId.M_MEDITATION
    override fun apply(context: StatusValueRecalcContext, level: Int) {
      context.addHpRegen(percent = 20 * level)
    }
  }

  private val conditionValueCalculator = ConditionValueCalculator()

  private val combatValuesPool = CombatValuesPool()

  private val passiveSkill = Skill(
    id = PASSIVE_SKILL_ID,
    identifier = SkillId.M_MEDITATION.name,
    strength = null,
    script = null,
    manaCost = 0,
    range = null,
    targetType = SkillTargetType.FRIENDLY,
    needsLineOfSight = false,
    requiredLevel = 0
  )

  private fun newWorld(
    script: StatusEffectScript,
    equipmentScriptRegistry: EquipmentScriptRegistry = EquipmentScriptRegistry(emptyList()),
    passiveSkillScriptRegistry: PassiveSkillScriptRegistry = passiveRegistry()
  ): Pair<EcsWorld, StatusEffectDefinitionRegistry> {
    val definitionRegistry = StatusEffectDefinitionRegistry()
    definitionRegistry.load(listOf(speedEffect, vitalityEffect, regenEffect, pulseEffect))

    val scriptRegistry = StatusEffectScriptRegistry(listOf(script))

    val world = testWorld(
      systems = listOf(
        StatusEffectDurationSystem(StatusEffectService(definitionRegistry, scriptRegistry), definitionRegistry, scriptRegistry),
        StatusValueRecalcSystem(
          definitionRegistry,
          scriptRegistry,
          EquipmentStatusContributor(equipmentScriptRegistry, ItemStatCatalog(), itemTemplatesOf(), essenceStatsOf(), itemEnchantmentScriptsOf()),
          passiveSkillScriptRegistry,
          conditionValueCalculator,
          combatValuesPool
        )
      )
    )
    return world to definitionRegistry
  }

  private fun passiveRegistry(vararg scripts: PassiveSkillScript) =
    PassiveSkillScriptRegistry(scripts.toList())

  /**
   * A registry with [TestPassiveScript] already bound to [passiveSkill]. Nothing here is castable, which is
   * exactly what makes [passiveSkill] passive now that `Skill.type` is gone.
   */
  private fun boundPassiveRegistry(): PassiveSkillScriptRegistry =
    passiveRegistry(TestPassiveScript()).apply { bind(listOf(passiveSkill)) { false } }

  private fun World.seedStatusValues(entity: EntityId) {
    add(entity, BaseStatusValues(strength = 10, intelligence = 10, vitality = 10, dexterity = 10, willpower = 10, agility = 10))
    add(entity, StatusValues(strength = 10, intelligence = 10, vitality = 10, dexterity = 10, willpower = 10, agility = 10))
  }

  @Test
  fun `a speed effect raises effective speed and reverts once it expires`() {
    val (world, registry) = newWorld(SpeedBuffScript(speedMultiplier = 1.5f, duration = 1.0))
    val entity = world.createEntity { }
    world.add(entity, Speed(2.0f))
    world.seedStatusValues(entity)

    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(SpeedBuffScript(duration = 1.0))))
      .applyEffect(world, entity, definitionId = speedEffect.id, level = 1)

    world.tick(0.1f)
    assertEquals(3.0f, world.get(entity, Speed::class)!!.speed, 0.001f)

    world.tick(1.0f) // fully expires the 1s duration
    assertTrue(world.get(entity, StatusEffects::class)!!.activeEffects.isEmpty())

    world.tick(0.1f) // recalc picks up the dirty marker deferred by the expiry tick
    assertEquals(2.0f, world.get(entity, Speed::class)!!.speed, 0.001f)
  }

  @Test
  fun `a vitality buff raises formula-driven max HP and reverts once it expires`() {
    val (world, registry) = newWorld(VitalityBuffScript(vitalityBonus = 20, duration = 1.0))
    val entity = world.createEntity { }
    world.seedStatusValues(entity)
    // Opts this entity into formula-derived pool maxima, the way both player spawners do. Without
    // it the recalc leaves Health.max alone - see the mob test below.
    world.add(entity, FormulaDrivenVitals)

    val baseMaxHp = conditionValueCalculator.computeMaxHp(level = 1, vitality = 10)
    val buffedMaxHp = conditionValueCalculator.computeMaxHp(level = 1, vitality = 30)
    world.add(entity, Health(current = baseMaxHp, max = baseMaxHp))
    // Guard: the buff must actually move the number, otherwise the assertions below prove nothing.
    assertTrue(buffedMaxHp > baseMaxHp)

    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(VitalityBuffScript(duration = 1.0))))
      .applyEffect(world, entity, definitionId = vitalityEffect.id, level = 1)

    world.tick(0.1f)
    assertEquals(buffedMaxHp, world.get(entity, Health::class)!!.max)

    world.tick(1.0f) // fully expires the 1s duration
    world.tick(0.1f) // recalc picks up the dirty marker deferred by the expiry tick
    assertEquals(baseMaxHp, world.get(entity, Health::class)!!.max)
  }

  @Test
  fun `a mob under a buff gets a block of its own, shared with an equally buffed one, and gets the species' back when it ends`() {
    val (world, registry) = newWorld(VitalityBuffScript(vitalityBonus = 20, duration = 1.0))
    val species = combatValuesPool.share(
      CombatValues.ofBase(
        level = 1,
        base = net.bestia.zone.battle.status.StatusValues(
          strength = 10, vitality = 10, intelligence = 10, agility = 10, willpower = 10, dexterity = 10
        )
      )
    )
    val buffed = world.createEntity { add(it, CombatStats(species)) }
    val twin = world.createEntity { add(it, CombatStats(species)) }
    val bystander = world.createEntity { add(it, CombatStats(species)) }

    val service = StatusEffectService(registry, StatusEffectScriptRegistry(listOf(VitalityBuffScript(duration = 1.0))))
    service.applyEffect(world, buffed, definitionId = vitalityEffect.id, level = 1)
    service.applyEffect(world, twin, definitionId = vitalityEffect.id, level = 1)

    world.tick(0.1f)
    val underBuff = world.get(buffed, CombatStats::class)!!.values
    assertEquals(30, underBuff.attributes.vitality)
    assertEquals(10, underBuff.base.vitality)
    // Twenty vitality is ten soft defence: half of it.
    assertEquals(species.defense.defense + 10, underBuff.defense.defense)
    assertSame(underBuff, world.get(twin, CombatStats::class)!!.values)
    assertSame(species, world.get(bystander, CombatStats::class)!!.values)

    world.tick(1.0f) // fully expires the 1s duration
    world.tick(0.1f) // recalc picks up the dirty marker deferred by the expiry tick
    assertSame(species, world.get(buffed, CombatStats::class)!!.values)
    assertSame(species, world.get(twin, CombatStats::class)!!.values)
  }

  @Test
  fun `a passive, worn gear and a status effect all fold into one RegenerationModifiers`() {
    val ringItem = Item(
      id = 6L, identifier = "regen_ring", weight = 1, type = Item.ItemType.EQUIP,
      script = "RegenRingScript", equipSlot = EquipmentSlot.FOOTGEAR,
      material = ItemMaterial.METAL
    )
    val equipmentScriptRegistry = EquipmentScriptRegistry(listOf(RegenRingScript()))
    equipmentScriptRegistry.bind(listOf(ringItem))

    val (world, registry) = newWorld(RegenBuffScript(), equipmentScriptRegistry, boundPassiveRegistry())
    val entity = world.createEntity { }
    world.seedStatusValues(entity)
    world.add(entity, KnownSkills(mutableMapOf(PASSIVE_SKILL_ID to 2)))
    val equipment = Equipment(EquipmentSlots.ALL)
    world.add(entity, equipment)
    equipment.equip(EquipmentSlot.FOOTGEAR, Equipment.EquippedItem(itemId = ringItem.id, uniqueId = 1L))

    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(RegenBuffScript())))
      .applyEffect(world, entity, definitionId = regenEffect.id, level = 1)

    world.tick(0.1f)

    // Passive (+20%/lv at level 2) and effect (+30%) sum additively; the ring's flat +2 is separate.
    assertEquals(
      RegenModifier(flat = 2, percent = 70),
      world.get(entity, RegenerationModifiers::class)!!.hp
    )
    // Pools nothing touched stay neutral rather than inheriting the HP bonus.
    assertEquals(RegenModifier(), world.get(entity, RegenerationModifiers::class)!!.mana)
  }

  @Test
  fun `RegenerationModifiers is rebuilt from scratch, so an expired buff stops contributing`() {
    // The CarryCapacity regression guard: this fails loudly if the write-back ever becomes `+=`
    // instead of an overwrite, or if the recalc starts from the previous result instead of base.
    val (world, registry) = newWorld(RegenBuffScript(duration = 1.0), passiveSkillScriptRegistry = boundPassiveRegistry())
    val entity = world.createEntity { }
    world.seedStatusValues(entity)
    world.add(entity, KnownSkills(mutableMapOf(PASSIVE_SKILL_ID to 1)))

    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(RegenBuffScript(duration = 1.0))))
      .applyEffect(world, entity, definitionId = regenEffect.id, level = 1)

    world.tick(0.1f)
    assertEquals(RegenModifier(percent = 50), world.get(entity, RegenerationModifiers::class)!!.hp)

    // Recalculating without anything changing must not double the contributions.
    world.add(entity, IsStatusValueDirty)
    world.tick(0.1f)
    assertEquals(RegenModifier(percent = 50), world.get(entity, RegenerationModifiers::class)!!.hp)

    world.tick(1.0f) // fully expires the 1s duration
    world.tick(0.1f) // recalc picks up the dirty marker deferred by the expiry tick

    // Back to the passive alone - the expired effect's 30% is gone rather than baked in.
    assertEquals(RegenModifier(percent = 20), world.get(entity, RegenerationModifiers::class)!!.hp)
  }

  @Test
  fun `a mob without KnownSkills gets no passive contribution`() {
    val (world, _) = newWorld(SpeedBuffScript(), passiveSkillScriptRegistry = boundPassiveRegistry())
    val mob = world.createEntity { }
    world.seedStatusValues(mob)

    world.add(mob, IsStatusValueDirty)
    world.tick(0.1f)

    assertEquals(RegenModifier(), world.get(mob, RegenerationModifiers::class)!!.hp)
  }

  @Test
  fun `a mob without FormulaDrivenVitals keeps its authored max HP through a status effect`() {
    // A mob's pool is content, not formula: it comes from its species row (Bestia.health). Without
    // the marker gate the recalc recomputed it with the *player* formula, and since a mob carries no
    // Level component that means level 1 - so a 500 HP boss became an 18 HP one the first time
    // anything applied a status effect to it, permanently, because CurMax.max clamps current down
    // with it.
    val (world, registry) = newWorld(VitalityBuffScript(vitalityBonus = 20, duration = 1.0))
    val mob = world.createEntity { }
    world.seedStatusValues(mob)
    world.add(mob, Health(current = 500, max = 500))

    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(VitalityBuffScript(duration = 1.0))))
      .applyEffect(world, mob, definitionId = vitalityEffect.id, level = 1)

    world.tick(0.1f)

    assertEquals(500, world.get(mob, Health::class)!!.max, "an authored pool must survive a recalc")
    assertEquals(500, world.get(mob, Health::class)!!.current)
    // The buff itself still lands - only the pool maximum is off limits, so debuffs and slows keep
    // working on mobs.
    assertEquals(30, world.get(mob, StatusValues::class)!!.vitality)
  }

  @Test
  fun `worn equipment raises effective status values and reverts when taken off`() {
    val bootsItem = Item(
      id = 4L, identifier = "boots", weight = 8, type = Item.ItemType.EQUIP,
      script = "AgilityBootsScript", equipSlot = EquipmentSlot.FOOTGEAR,
      material = ItemMaterial.LEATHER
    )
    val equipmentScriptRegistry = EquipmentScriptRegistry(listOf(AgilityBootsScript()))
    equipmentScriptRegistry.bind(listOf(bootsItem))

    val (world, _) = newWorld(SpeedBuffScript(), equipmentScriptRegistry)
    val entity = world.createEntity { }
    world.seedStatusValues(entity)
    val equipment = Equipment(EquipmentSlots.ALL)
    world.add(entity, equipment)

    equipment.equip(EquipmentSlot.FOOTGEAR, Equipment.EquippedItem(itemId = bootsItem.id, uniqueId = 1L))
    world.add(entity, IsStatusValueDirty)
    world.tick(0.1f)
    assertEquals(15, world.get(entity, StatusValues::class)!!.agility)

    equipment.unequip(EquipmentSlot.FOOTGEAR)
    world.add(entity, IsStatusValueDirty)
    world.tick(0.1f)
    assertEquals(10, world.get(entity, StatusValues::class)!!.agility)
  }

  @Test
  fun `a status effect stacks on top of the equipment bonus rather than replacing it`() {
    val bootsItem = Item(
      id = 4L, identifier = "boots", weight = 8, type = Item.ItemType.EQUIP,
      script = "AgilityBootsScript", equipSlot = EquipmentSlot.FOOTGEAR,
      material = ItemMaterial.LEATHER
    )
    val equipmentScriptRegistry = EquipmentScriptRegistry(listOf(AgilityBootsScript()))
    equipmentScriptRegistry.bind(listOf(bootsItem))

    val (world, registry) = newWorld(VitalityBuffScript(vitalityBonus = 20), equipmentScriptRegistry)
    val entity = world.createEntity { }
    world.seedStatusValues(entity)
    val equipment = Equipment(EquipmentSlots.ALL)
    world.add(entity, equipment)
    equipment.equip(EquipmentSlot.FOOTGEAR, Equipment.EquippedItem(itemId = bootsItem.id, uniqueId = 1L))

    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(VitalityBuffScript(vitalityBonus = 20))))
      .applyEffect(world, entity, definitionId = vitalityEffect.id, level = 1)

    world.tick(0.1f)
    val values = world.get(entity, StatusValues::class)!!
    assertEquals(15, values.agility) // from the boots
    assertEquals(30, values.vitality) // from the buff
  }

  @Test
  fun `re-applying a REFRESH_DURATION effect resets its remaining time instead of stacking`() {
    val (world, registry) = newWorld(SpeedBuffScript(duration = 1.0))
    val entity = world.createEntity { }
    world.add(entity, Speed(2.0f))
    world.seedStatusValues(entity)
    val service = StatusEffectService(registry, StatusEffectScriptRegistry(listOf(SpeedBuffScript(duration = 1.0))))

    service.applyEffect(world, entity, definitionId = speedEffect.id, level = 1)
    world.tick(0.5f)
    service.applyEffect(world, entity, definitionId = speedEffect.id, level = 1)

    assertEquals(1, world.get(entity, StatusEffects::class)!!.activeEffects.size)
    assertEquals(1.0f, world.get(entity, StatusEffects::class)!!.activeEffects.single().remainingSeconds, 0.001f)
  }

  @Test
  fun `refreshing an effect does not rebuild status values`() {
    val (world, registry) = newWorld(SpeedBuffScript(duration = 5.0))
    val entity = world.createEntity { }
    world.add(entity, Speed(2.0f))
    world.seedStatusValues(entity)
    val service = StatusEffectService(registry, StatusEffectScriptRegistry(listOf(SpeedBuffScript(duration = 5.0))))

    service.applyEffect(world, entity, definitionId = speedEffect.id, level = 1)
    world.tick(0.1f)
    service.applyEffect(world, entity, definitionId = speedEffect.id, level = 1)

    assertFalse(world.has(entity, IsStatusValueDirty::class), "an aura's refresh would rebuild everyone in range")
  }

  @Test
  fun `an effect that acts over time does so on its own interval`() {
    val pulse = PulseScript()
    val (world, registry) = newWorld(pulse)
    val host = world.createEntity { }
    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(pulse))).applyEffect(world, host, pulseEffect.id, level = 1)

    repeat(4) { world.tick(1.0f) }
    // A pulse runs between two ticks, so the last one needs the next tick to start.
    world.tick(0f)

    assertEquals(listOf(host, host), pulse.pulsedHosts, "a two-second interval over four seconds is two pulses")
  }

  @Test
  fun `an effect stops acting when its host is gone`() {
    val pulse = PulseScript()
    val (world, registry) = newWorld(pulse)
    val host = world.createEntity { }
    StatusEffectService(registry, StatusEffectScriptRegistry(listOf(pulse))).applyEffect(world, host, pulseEffect.id, level = 1)

    world.tick(1.0f)
    world.destroy(host)
    repeat(3) { world.tick(1.0f) }

    assertTrue(pulse.pulsedHosts.isEmpty())
  }

  private companion object {
    const val PASSIVE_SKILL_ID = 99L
  }
}
