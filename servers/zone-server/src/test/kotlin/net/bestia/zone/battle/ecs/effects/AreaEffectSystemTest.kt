package net.bestia.zone.battle.ecs.effects

import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.battle.Size
import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ecs.status.Nature
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.battle.damage.SkillFxSMSG
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PropVitality
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import net.bestia.zone.prop.PropPromotionService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.ecs.core.EcsWorld
import kotlin.math.abs

class AreaEffectSystemTest {

  private val aoi = EntityAOIService()
  private val outMessageProcessor = mockk<OutMessageProcessor>(relaxed = true)

  /**
   * The real service, not a mock: it is what makes an area effect hit a static prop at all, and a relaxed mock
   * would answer `false` and quietly restore the behaviour this test exists to pin.
   */
  private val propPromotion = PropPromotionService(
    mockk(relaxed = true) { every { of(any()) } returns null }
  )

  private val sut = AreaEffectSystem(aoi, outMessageProcessor, propPromotion, AreaDamageReceiver.NONE)
  private val world: EcsWorld = testWorld(systems = listOf(sut))

  /** The world's AOI index is fed by ZoneEngine's dirty-position pass, which no test world runs. */
  private fun victimAt(position: Vec3L, dead: Boolean = false): EntityId {
    val id = world.createEntity { entityId ->
      add(entityId, Position.fromVec3(position))
      add(entityId, Health(current = 500, max = 500))
      if (dead) add(entityId, Dead())
    }
    aoi.setEntityPosition(id, position)
    return id
  }

  private fun emberAt(center: Vec3L, caster: EntityId = CASTER_ID, hitsPerTick: Int = 1): EntityId {
    val id = world.createEntity { entityId ->
      add(entityId, Position.fromVec3(center))
      add(
        entityId,
        AreaEffect.lasting(
          casterId = caster,
          skillId = SKILL_ID,
          skillLevel = 1,
          radiusTiles = 1,
          damagePerTick = DAMAGE_PER_TICK,
          tickIntervalSeconds = TICK_INTERVAL,
          durationSeconds = DURATION,
          hitsPerTick = hitsPerTick
        )
      )
    }
    aoi.setEntityPosition(id, center)
    return id
  }

  /** Damage is staged rather than applied, and drained by ReceivedDamageSystem, which is not under test. */
  private fun stagedDamage(id: EntityId): Int = world.get(id, IncomingDamage::class)?.total() ?: 0

  @Test
  fun `nine point six seconds at one point two per tick deals exactly eight ticks`() {
    val victim = victimAt(CENTER)
    emberAt(CENTER)

    // Tick at the real 20 Hz rate rather than in one jump, so the accumulator is exercised the way
    // the engine drives it.
    repeat(200) { world.tick(0.05f) }

    assertEquals(8 * DAMAGE_PER_TICK, stagedDamage(victim), "expected exactly eight ticks of damage")
  }

  @Test
  fun `a radius of one covers the three by three around the centre and nothing beyond`() {
    val inside = victimAt(Vec3L(CENTER.x + 1, CENTER.y - 1, CENTER.z))
    val outside = victimAt(Vec3L(CENTER.x + 2, CENTER.y, CENTER.z))
    emberAt(CENTER)

    world.tick(TICK_INTERVAL)

    assertEquals(DAMAGE_PER_TICK, stagedDamage(inside), "a tile diagonally adjacent to the centre is inside a 3x3")
    assertEquals(0, stagedDamage(outside), "two tiles out is beyond a 3x3")
  }

  @Test
  fun `an area that harms only certain kinds leaves other foes alone`() {
    val undead = victimAt(Vec3L(CENTER.x + 1, CENTER.y, CENTER.z))
    world.add(undead, Nature(Element.UNDEAD, Size.MEDIUM, kind = BestiaKind.UNDEAD))
    val beast = victimAt(Vec3L(CENTER.x - 1, CENTER.y, CENTER.z))
    world.add(beast, Nature(Element.NORMAL, Size.MEDIUM, kind = BestiaKind.BEAST))
    patchAt(CENTER, AreaMechanics(foeKinds = setOf(BestiaKind.UNDEAD)))

    world.tick(TICK_INTERVAL)

    assertEquals(DAMAGE_PER_TICK, stagedDamage(undead))
    assertEquals(0, stagedDamage(beast))
  }

  @Test
  fun `an area that harms only the unholy finds an Undead by its element too`() {
    val undeadDragon = victimAt(Vec3L(CENTER.x + 1, CENTER.y, CENTER.z))
    world.add(undeadDragon, Nature(Element.UNDEAD_4, Size.BIG, kind = BestiaKind.DRAGON))
    val beast = victimAt(Vec3L(CENTER.x - 1, CENTER.y, CENTER.z))
    world.add(beast, Nature(Element.NORMAL, Size.MEDIUM, kind = BestiaKind.BEAST))
    patchAt(CENTER, AreaMechanics(foeKinds = setOf(BestiaKind.DEMON, BestiaKind.UNDEAD), foeElements = setOf(Element.UNDEAD)))

    world.tick(TICK_INTERVAL)

    assertEquals(DAMAGE_PER_TICK, stagedDamage(undeadDragon))
    assertEquals(0, stagedDamage(beast))
  }

  @Test
  fun `the unholy bonus raises the damage on a Demon and leaves others as they are`() {
    val demon = victimAt(Vec3L(CENTER.x + 1, CENTER.y, CENTER.z))
    world.add(demon, Nature(Element.SHADOW, Size.MEDIUM, kind = BestiaKind.DEMON))
    val beast = victimAt(Vec3L(CENTER.x - 1, CENTER.y, CENTER.z))
    world.add(beast, Nature(Element.NORMAL, Size.MEDIUM, kind = BestiaKind.BEAST))
    patchAt(CENTER, AreaMechanics(unholyBonusPercent = 100))

    world.tick(TICK_INTERVAL)

    assertEquals(2 * DAMAGE_PER_TICK, stagedDamage(demon))
    assertEquals(DAMAGE_PER_TICK, stagedDamage(beast))
  }

  @Test
  fun `a strike lands on one spot of the area, not the whole of it`() {
    val victims = (-3L..3L).flatMap { x -> (-3L..3L).map { y -> victimAt(Vec3L(CENTER.x + x, CENTER.y + y, CENTER.z)) } }
    patchAt(CENTER, AreaMechanics(strikeRadiusTiles = 0).copy(strikeRadiusTiles = 1), radius = 3)

    world.tick(TICK_INTERVAL)

    val hit = victims.count { stagedDamage(it) > 0 }
    assertTrue(hit in 1..9, "one strike covers at most the 3x3 around where it fell, hit $hit")
  }

  @Test
  fun `an elemental spell area is weighed by element and resistance and less the victim's MDEF`() {
    val fireProof = victimAt(Vec3L(CENTER.x + 1, CENTER.y, CENTER.z))
    val baseline = CombatValues.OBJECT_BASELINE
    world.add(
      fireProof,
      CombatStats(
        baseline.copy(elementResistance = mapOf(Element.FIRE to 50), defense = baseline.defense.copy(magicDefense = 2))
      )
    )
    val waterBody = victimAt(Vec3L(CENTER.x - 1, CENTER.y, CENTER.z))
    world.add(waterBody, Nature(Element.WATER, Size.MEDIUM, kind = BestiaKind.AQUATIC))
    val caster = world.createEntity { casterId -> add(casterId, Master(masterId = 1L)) }
    world.createEntity { entityId ->
      add(entityId, Position.fromVec3(CENTER))
      add(
        entityId,
        AreaEffect(
          casterId = caster, skillId = SKILL_ID, skillLevel = 1, radiusTiles = 1, damagePerTick = 100,
          tickIntervalSeconds = TICK_INTERVAL, remainingTicks = 1, element = Element.FIRE,
          mechanics = AreaMechanics(landsAsElementalSpell = true)
        )
      )
    }.also { aoi.setEntityPosition(it, CENTER) }

    world.tick(TICK_INTERVAL)

    assertEquals(100 * 50 / 100 - 2, stagedDamage(fireProof))
    assertEquals(100 * 50 / 100, stagedDamage(waterBody), "water halves fire")
  }

  /** A master's patch, so the wild creatures in it are its foes. */
  private fun patchAt(center: Vec3L, mechanics: AreaMechanics, radius: Long = 1): EntityId {
    val caster = world.createEntity { casterId -> add(casterId, Master(masterId = 1L)) }
    val id = world.createEntity { entityId ->
      add(entityId, Position.fromVec3(center))
      add(
        entityId,
        AreaEffect(
          casterId = caster, skillId = SKILL_ID, skillLevel = 1, radiusTiles = radius,
          damagePerTick = DAMAGE_PER_TICK, tickIntervalSeconds = TICK_INTERVAL, remainingTicks = 3, mechanics = mechanics
        )
      )
    }
    aoi.setEntityPosition(id, center)
    return id
  }

  @Test
  fun `an area with lifesteal heals its caster for its share of each tick`() {
    val caster = world.createEntity { casterId ->
      add(casterId, Master(masterId = 1L))
      add(casterId, Health(current = 100, max = 500))
    }
    val victim = victimAt(CENTER)
    world.createEntity { entityId ->
      add(entityId, Position.fromVec3(CENTER))
      add(
        entityId,
        AreaEffect(
          casterId = caster, skillId = SKILL_ID, skillLevel = 1, radiusTiles = 1,
          damagePerTick = DAMAGE_PER_TICK, tickIntervalSeconds = TICK_INTERVAL, remainingTicks = 1,
          mechanics = AreaMechanics(lifesteal = 0.5f)
        )
      )
    }.also { aoi.setEntityPosition(it, CENTER) }

    world.tick(TICK_INTERVAL)

    assertEquals(DAMAGE_PER_TICK, stagedDamage(victim))
    assertEquals(100 + DAMAGE_PER_TICK / 2, world.get(caster, Health::class)!!.current)
  }

  @Test
  fun `a footprint spares what stands inside the cube but outside the shape`() {
    val onShape = victimAt(Vec3L(CENTER.x + 3, CENTER.y, CENTER.z))
    val offShape = victimAt(Vec3L(CENTER.x - 3, CENTER.y, CENTER.z))
    world.createEntity { entityId ->
      add(entityId, Position.fromVec3(CENTER))
      add(
        entityId,
        AreaEffect(
          casterId = CASTER_ID, skillId = SKILL_ID, skillLevel = 1, radiusTiles = 5,
          damagePerTick = DAMAGE_PER_TICK, tickIntervalSeconds = TICK_INTERVAL, remainingTicks = 1,
          footprint = { x, _ -> x > CENTER.x }
        )
      )
    }

    world.tick(TICK_INTERVAL)

    assertEquals(DAMAGE_PER_TICK, stagedDamage(onShape))
    assertEquals(0, stagedDamage(offShape), "inside the cube but outside the footprint")
  }

  @Test
  fun `the patch is destroyed once its last tick has landed`() {
    val victim = victimAt(CENTER)
    val patch = emberAt(CENTER)

    repeat(200) { world.tick(0.05f) }

    assertFalse(world.isAlive(patch), "the effect entity should be gone once it burnt out")
    assertEquals(8 * DAMAGE_PER_TICK, stagedDamage(victim))
  }

  @Test
  fun `a long frame delivers every tick it swallowed rather than dropping them`() {
    val victim = victimAt(CENTER)
    emberAt(CENTER)

    // One 5s stall covers four whole intervals.
    world.tick(5f)

    assertEquals(4 * DAMAGE_PER_TICK, stagedDamage(victim))
  }

  @Test
  fun `the dead and the health-less are skipped`() {
    val corpse = victimAt(CENTER, dead = true)
    val scenery = world.createEntity { entityId -> add(entityId, Position.fromVec3(CENTER)) }
      .also { aoi.setEntityPosition(it, CENTER) }
    emberAt(CENTER)

    world.tick(TICK_INTERVAL)

    assertEquals(0, stagedDamage(corpse))
    assertFalse(world.has(scenery, IncomingDamage::class), "an entity with no Health takes no damage")
  }

  @Test
  fun `a patch never burns its own caster but still hits everyone else`() {
    val caster = victimAt(CENTER)
    val bystander = victimAt(Vec3L(CENTER.x + 1, CENTER.y, CENTER.z))
    emberAt(CENTER, caster = caster)

    world.tick(TICK_INTERVAL)

    assertEquals(0, stagedDamage(caster))
    assertEquals(DAMAGE_PER_TICK, stagedDamage(bystander))
  }

  @Test
  fun `a fire that outlives its caster still spares what the caster's account owns`() {
    val caster = victimAt(CENTER).also { world.add(it, Account(accountId = OWNER)) }
    val ownBestia = victimAt(CENTER).also { world.add(it, Account(accountId = OWNER)) }
    val stranger = victimAt(CENTER).also { world.add(it, Account(accountId = OWNER + 1)) }
    val patch = AreaEffectSpawner().spawn(
      world, CENTER, visualId = null,
      effect = AreaEffect.lasting(
        casterId = caster, skillId = SKILL_ID, skillLevel = 1, radiusTiles = 1,
        damagePerTick = DAMAGE_PER_TICK, tickIntervalSeconds = TICK_INTERVAL, durationSeconds = DURATION
      )
    )
    aoi.setEntityPosition(patch, CENTER)

    world.destroy(caster)
    world.tick(TICK_INTERVAL)

    assertEquals(0, stagedDamage(ownBestia))
    assertEquals(DAMAGE_PER_TICK, stagedDamage(stranger))
  }

  @Test
  fun `two patches on one target both stage their damage instead of one replacing the other`() {
    val victim = victimAt(CENTER)
    emberAt(CENTER)
    emberAt(CENTER)

    world.tick(TICK_INTERVAL)

    assertEquals(2 * DAMAGE_PER_TICK, stagedDamage(victim))
  }

  @Test
  fun `every random strike is shown where it lands, the last one too`() {
    val shown = mutableListOf<SkillFxSMSG>()
    val storm = patchAt(CENTER, AreaMechanics(strikeRadiusTiles = 1), radius = 2)
    var isSeen = true
    every { outMessageProcessor.sendToObserversOf(world, storm, capture(shown)) } answers {
      isSeen = isSeen && world.isAlive(storm)
    }

    repeat(4) { world.tick(TICK_INTERVAL) }

    assertFalse(world.isAlive(storm))
    assertEquals(3, shown.size)
    assertTrue(isSeen, "nobody is told about an area that is gone")
    assertTrue(shown.all { it.moment == SkillFxSMSG.Moment.STRUCK && it.skillId == SKILL_ID })
    assertTrue(shown.all { abs(it.at.x - CENTER.x) <= 2 && abs(it.at.y - CENTER.y) <= 2 })
  }

  @Test
  fun `a strike hits whoever stands where it is shown`() {
    val shown = mutableListOf<SkillFxSMSG>()
    val storm = patchAt(CENTER, AreaMechanics(strikeRadiusTiles = 1), radius = 2)
    every { outMessageProcessor.sendToObserversOf(world, storm, capture(shown)) } returns Unit
    val victims = (-4L..4L).flatMap { dx -> (-4L..4L).map { dy -> Vec3L(CENTER.x + dx, CENTER.y + dy, CENTER.z) } }
      .associateWith { victimAt(it) }

    world.tick(TICK_INTERVAL)

    val at = shown.single().at
    victims.forEach { (tile, victim) ->
      val isStruck = abs(tile.x - at.x) <= 1 && abs(tile.y - at.y) <= 1
      assertEquals(if (isStruck) DAMAGE_PER_TICK else 0, stagedDamage(victim), "at $tile, struck at $at")
    }
  }

  @Test
  fun `an area that covers all of its ground shows no strikes`() {
    victimAt(CENTER)
    emberAt(CENTER)

    world.tick(TICK_INTERVAL)

    verify(exactly = 0) { outMessageProcessor.sendToObserversOf(any(), any(), ofType<SkillFxSMSG>()) }
  }

  @Test
  fun `a tick of several hits is staged once and shown as that many`() {
    val shown = mutableListOf<DamageEntitySMSG>()
    val victim = victimAt(CENTER)
    every { outMessageProcessor.sendToObserversOf(world, victim, capture(shown)) } returns Unit
    emberAt(CENTER, hitsPerTick = 5)

    world.tick(TICK_INTERVAL)

    assertEquals(DAMAGE_PER_TICK, stagedDamage(victim))
    assertEquals(5, shown.single().div)
  }

  @Test
  fun `a patch never damages itself`() {
    val patch = emberAt(CENTER)

    world.tick(TICK_INTERVAL)

    assertTrue(world.isAlive(patch))
    assertFalse(world.has(patch, IncomingDamage::class))
  }

  private companion object {
    val CENTER = Vec3L(10, 10, 0)
    const val CASTER_ID = 4242L
    const val OWNER = 77L
    const val SKILL_ID = 2000L
    const val DAMAGE_PER_TICK = 7
    const val TICK_INTERVAL = 1.2f
    const val DURATION = 9.6f
  }

  /**
   * The case `AoiLayer.ALL` was chosen for and did not deliver: *"a fire that spares the trees is the
   * defect"*. A pristine prop has no `Health`, so before promotion moved into the damage path this loop
   * skipped every one of them and `Ember` burnt no trees at all.
   */
  @Test
  fun `a static prop in the blast is promoted and damaged`() {
    val at = Vec3L(4, 4, 0)
    val prop = world.createEntity { entityId ->
      add(entityId, PropPose(at, yaw = 0f))
      add(entityId, PropVitality(maxHp = 120))
      add(entityId, WorldObjectIdentity(propId = 99L, latticeVersion = 1L))
    }
    aoi.setEntityPosition(prop, at)

    world.createEntity { entityId ->
      add(entityId, Position.fromVec3(at))
      add(entityId, AreaEffect.lasting(
        casterId = CASTER_ID, skillId = 2000L, skillLevel = 1, radiusTiles = 2,
        damagePerTick = 10, tickIntervalSeconds = 0.1f, durationSeconds = 1f
      ))
    }

    world.tick(0.2f)

    assertTrue(world.has(prop, Health::class), "the prop was never promoted")
    assertTrue((world.get(prop, IncomingDamage::class)?.total() ?: 0) > 0, "the prop took no damage")
  }
}
