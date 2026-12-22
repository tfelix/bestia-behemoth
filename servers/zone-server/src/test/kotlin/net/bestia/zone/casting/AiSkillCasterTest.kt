package net.bestia.zone.casting

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.BattleContextFactory
import net.bestia.zone.battle.BattleContextFixture
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.AiSkillCaster.Result
import net.bestia.zone.casting.ecs.CastingSystem
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PropPromotionService
import net.bestia.zone.skill.SkillArchetype
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillMechanics
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How a creature its AI plays uses its skills: with a cast bar for an area attack, at once for the rest. */
class AiSkillCasterTest {

  /** Lands nothing itself, but says where and at whom each cast was aimed. */
  private class Script : BasicMagicSkillStrategy(LineOfSightService()) {
    val aims = mutableListOf<Vec3L>()
    val targets = mutableListOf<EntityId?>()
    var isUseful = true

    override fun isUseful(world: World, skill: Skill, casterId: EntityId, targetId: EntityId): Boolean {
      return isUseful
    }

    override fun strengthOf(ctx: SkillContext): Float {
      return ctx.skillLevel * 10f
    }

    override fun execute(ctx: SkillContext): Damage? {
      aims += ctx.aimedAt
      targets += ctx.targetEntityId

      return null
    }
  }

  private val clock = SteppedClock()
  private val cooldowns = SkillCooldownService(clock)
  private val script = Script()
  private val strategies = SkillStrategyFactory(listOf(script))
  private val skills = SkillExecutionService(
    mockk<SkillRepository> { every { findAll() } returns CATALOGUE }, strategies, contextFactory(), cooldowns
  ).also { it.warmUp() }
  private val caster = AiSkillCaster(skills, strategies, cooldowns)

  private val world = testWorld(systems = listOf(CastingSystem(skills)))
  private val mob = fighter(Vec3L(0, 0, 0)).also { id ->
    world.add(id, KnownSkills(CATALOGUE.associate { it.id to 1 }.toMutableMap()))
    world.add(id, Mana(100, 100))
  }
  private val player = fighter(Vec3L(4, 0, 0)).also { world.add(it, Master(1L)) }

  @Test
  fun `an area attack marks the tile its target stands on, in red, for the catalogue's cast time`() {
    assertEquals(Result.CASTING, caster.cast(world, mob, BURST, player))

    val cast = assertNotNull(world.get(mob, Casting::class))
    assertEquals(Vec3L(4, 0, 0), cast.targetPosition)
    assertNull(cast.targetEntityId)
    assertEquals(2f, cast.totalSeconds, "10 WIL does not shorten it")
    assertEquals(2, cast.area?.tiles)
    assertEquals(true, cast.area?.harmsPlayers)
  }

  @Test
  fun `it lands on the marked tile, not on a target that stepped out`() {
    caster.cast(world, mob, BURST, player)
    world.get(player, Position::class)!!.y = 5

    run(seconds = 1.9f)
    assertEquals(emptyList(), script.aims, "the bar is still running")

    run(seconds = 0.2f)
    assertEquals(listOf(Vec3L(4, 0, 0)), script.aims)
    assertEquals(listOf<EntityId?>(null), script.targets)
    assertEquals(80, world.get(mob, Mana::class)?.current)
    assertFalse(world.has(mob, Casting::class))
  }

  @Test
  fun `a skill at one target and an area heal land without a bar, the heal on its caster`() {
    assertEquals(Result.LANDED, caster.cast(world, mob, BOLT, player))
    assertEquals(Result.LANDED, caster.cast(world, mob, HEAL, player))
    run(seconds = 0.1f)

    assertFalse(world.has(mob, Casting::class))
    assertEquals(listOf<EntityId?>(player, mob), script.targets)
    assertEquals(listOf(Vec3L(4, 0, 0), Vec3L(0, 0, 0)), script.aims)
  }

  @Test
  fun `an area attack without a cast time lands at once, on the ground`() {
    assertEquals(Result.LANDED, caster.cast(world, mob, INSTANT, player))
    run(seconds = 0.1f)

    assertEquals(listOf(Vec3L(4, 0, 0)), script.aims)
    assertEquals(listOf<EntityId?>(null), script.targets)
  }

  @Test
  fun `a burst around the caster waits until it reaches its target`() {
    assertEquals(Result.REFUSED, caster.cast(world, mob, NOVA, player), "4 tiles off, and it reaches 2")

    world.get(player, Position::class)!!.x = 2
    assertEquals(Result.CASTING, caster.cast(world, mob, NOVA, player))

    val cast = world.get(mob, Casting::class)
    assertEquals(Vec3L(0, 0, 0), cast?.targetPosition)
    assertEquals(true, cast?.area?.aroundCaster)
  }

  @Test
  fun `a cast that was broken off is not started again at once`() {
    caster.cast(world, mob, BURST, player)
    world.remove(mob, Casting::class)

    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player))
    assertEquals(Result.LANDED, caster.cast(world, mob, BOLT, player), "only a cast bar has to wait")

    clock.advanceMillis(5_900)
    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player))
    clock.advanceMillis(200)
    assertEquals(Result.CASTING, caster.cast(world, mob, BURST, player))
  }

  @Test
  fun `no bar starts for a cast that could not land`() {
    world.get(mob, Mana::class)!!.current = 19
    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player), "it costs 20 mana")
    world.get(mob, Mana::class)!!.current = 100

    world.get(player, Position::class)!!.x = 7
    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player), "it reaches 6 tiles")
    world.get(player, Position::class)!!.x = 4

    cooldowns.start(world, mob, BURST, seconds = 1f)
    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player), "it is cooling down")

    assertEquals(Result.REFUSED, caster.cast(world, player, BURST, mob), "the player does not know it")
    assertFalse(world.has(mob, Casting::class))
  }

  @Test
  fun `no bar starts at a master who is already dead`() {
    Dead.markOnce(world, player)

    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player))
  }

  @Test
  fun `no bar starts at a target that hides`() {
    world.add(player, StatusEffects(mutableListOf(ActiveStatusEffect(StatusEffectId.HIDING.id, 1, 10f))))

    assertEquals(Result.REFUSED, caster.cast(world, mob, BURST, player))
  }

  @Test
  fun `a skill is not worth a try before it has recovered`() {
    assertTrue(caster.isWorthCasting(world, mob, BOLT, player))

    cooldowns.start(world, mob, BOLT, seconds = 1f)
    assertFalse(caster.isWorthCasting(world, mob, BOLT, player))

    clock.advanceMillis(1_000)
    assertTrue(caster.isWorthCasting(world, mob, BOLT, player))
  }

  @Test
  fun `after a cast bar no other area attack is worth a try, but a bolt is`() {
    caster.cast(world, mob, BURST, player)

    assertFalse(caster.isWorthCasting(world, mob, INSTANT, player))
    assertTrue(caster.isWorthCasting(world, mob, BOLT, player))
  }

  @Test
  fun `a skill its script calls useless is not worth a try`() {
    script.isUseful = false

    assertFalse(caster.isWorthCasting(world, mob, BOLT, player))
  }

  @Test
  fun `a skill is weighed at the level the creature knows it at`() {
    world.add(mob, KnownSkills(mutableMapOf(BOLT to 7)))

    assertEquals(70f, caster.strengthOf(world, mob, BOLT, player))
    assertEquals(0f, caster.strengthOf(world, mob, HEAL, player), "it does not know it")
  }

  @Test
  fun `a creature a player controls spares the players, so its mark is not red`() {
    world.add(mob, StatusEffects(mutableListOf(ActiveStatusEffect(StatusEffectId.CONTROLLED.id, 1, 10f))))
    val prey = fighter(Vec3L(3, 0, 0))

    assertEquals(Result.CASTING, caster.cast(world, mob, BURST, prey))
    assertEquals(false, world.get(mob, Casting::class)?.area?.harmsPlayers)
    assertTrue(world.isAlive(prey))
  }

  private fun run(seconds: Float) {
    repeat((seconds / TICK).toInt()) { world.tick(TICK) }
    world.tick(0f)
  }

  private fun fighter(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, BattleContextFixture.combatStats())
    }
  }

  private fun contextFactory(): SkillContextFactory {
    val worldServices = SkillWorldServices(
      aoi = mockk(relaxed = true),
      structures = mockk(relaxed = true),
      areaEffectSpawner = mockk(relaxed = true),
      groundFire = mockk(relaxed = true),
      statusEffects = mockk(relaxed = true),
      messages = mockk(relaxed = true),
      crafting = mockk(relaxed = true),
      towns = mockk(relaxed = true),
      spoor = mockk(relaxed = true),
      chunkStream = mockk(relaxed = true),
      lootItems = mockk(relaxed = true),
      speech = mockk(relaxed = true),
      forcedMovement = mockk(relaxed = true),
      castCancel = mockk(relaxed = true),
      gear = mockk(relaxed = true),
      groundItemDispel = mockk(relaxed = true),
      plagiarism = null,
    )

    return SkillContextFactory(
      BattleContextFactory(PropPromotionService(mockk(relaxed = true))), worldServices, SkillExecutionConfig()
    )
  }

  private class SteppedClock(private var now: Instant = Instant.EPOCH) : Clock() {
    fun advanceMillis(millis: Long) {
      now = now.plusMillis(millis)
    }

    override fun instant(): Instant {
      return now
    }

    override fun getZone(): ZoneId {
      return ZoneOffset.UTC
    }

    override fun withZone(zone: ZoneId): Clock {
      return this
    }
  }

  private companion object {
    const val TICK = 0.05f

    const val BURST = 1L
    const val NOVA = 2L
    const val INSTANT = 3L
    const val HEAL = 4L
    const val BOLT = 5L

    val CATALOGUE = listOf(
      skill(BURST, SkillArchetype.AOE, castTime = 2f),
      skill(NOVA, SkillArchetype.AOE, castTime = 2f, mechanics = SkillMechanics(selfCentred = true)),
      skill(INSTANT, SkillArchetype.DOT, castTime = 0f),
      skill(HEAL, SkillArchetype.HEAL, castTime = 1.5f),
      skill(BOLT, SkillArchetype.BOLT, castTime = 1.5f, targetType = SkillTargetType.ENEMY),
    )

    fun skill(
      id: Long,
      archetype: SkillArchetype,
      castTime: Float,
      targetType: SkillTargetType = SkillTargetType.AOE_GROUND,
      mechanics: SkillMechanics = SkillMechanics.NONE,
    ): Skill {
      return Skill(
        id = id,
        identifier = "skill_" + "x".repeat(id.toInt()),
        strength = null,
        script = "Script",
        manaCost = 20,
        range = 6,
        targetType = targetType,
        aoeRadius = if (targetType == SkillTargetType.AOE_GROUND) 2.0 else null,
        needsLineOfSight = false,
        requiredLevel = 0,
        cooldown = 12f,
        castTime = castTime,
        archetype = archetype,
        mechanics = mechanics,
      )
    }
  }
}
