package net.bestia.zone.casting.net

import io.mockk.mockk
import io.mockk.every
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.battle.ActionGuard
import net.bestia.zone.battle.damage.ownByPlayer
import net.bestia.zone.battle.damage.wardPlayer
import net.bestia.zone.casting.SkillLevelCost
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.skill.SkillArea
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.logout.ecs.LogoutCancelService
import net.bestia.zone.logout.ecs.LogoutIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.util.EntityId
import net.bestia.zone.prop.PropPromotionService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.casting.SkillCheckService
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillExecutionService
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.casting.SkillStrategyFactory
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId

/**
 * The cast-time branch, which is the whole job of this handler: an instant skill is handed straight to
 * [SkillExecutionService], a channelled one waits behind a [Casting] component for `CastingSystem`.
 *
 * Worth pinning because getting it wrong is silent from here and loud two layers down - `Casting` refuses a
 * non-positive `totalSeconds`, so putting every skill through the channelled branch throws inside the
 * handler, and `InMessageProcessor` turns a handler exception into a dropped connection.
 */
class ActivateSkillHandlerTest {

  /** Castable, and does nothing: what the handler does with a strategy is all these tests are about. */
  private class TestScript : SkillStrategy {
    override fun isCastPossible(ctx: SkillContext) = true
    override fun execute(ctx: SkillContext): Damage? = null
  }

  private class AreaScript : SkillStrategy {
    override fun costOf(skill: Skill, level: Int): SkillLevelCost {
      return SkillLevelCost.of(skill).copy(area = SkillArea(tiles = level))
    }

    override fun isCastPossible(ctx: SkillContext) = true
    override fun execute(ctx: SkillContext): Damage? = null
  }

  private class HideToggle : SkillStrategy {
    override val toggledStatus = StatusEffectId.HIDDEN
    override fun isCastPossible(ctx: SkillContext) = true
    override fun execute(ctx: SkillContext): Damage? = null
  }

  private val world = testWorld()
  private val skillExecution = mockk<SkillExecutionService>(relaxed = true)
  private val messages = mockk<OutMessageProcessor>(relaxed = true)
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)

  private fun handlerFor(caster: EntityId, skill: Skill, script: SkillStrategy = TestScript()): ActivateSkillHandler {
    val connectionInfoService = ConnectionInfoService()
    connectionInfoService.activateSession(ACCOUNT_ID, masterId = 1L, masterEntityId = caster)

    every { skillExecution.skillOf(skill.id) } returns skill
    every { skillExecution.isReady(any(), any(), skill.id) } returns true

    return ActivateSkillHandler(
      connectionInfoService = connectionInfoService,
      skillCheckService = SkillCheckService(world),
      skillStrategyFactory = SkillStrategyFactory(listOf(script)),
      skillExecutionService = skillExecution,
      logoutCancelService = LogoutCancelService(io.mockk.mockk(relaxed = true)),
      deadActionGuard = DeadActionGuard(),
      actionGuard = ActionGuard(),
      unrulyGuard = mockk(relaxed = true),
      propPromotion = PropPromotionService(mockk(relaxed = true)),
      outMessageProcessor = messages,
      statusEffects = statusEffects,
    )
  }

  @Test
  fun `recasting a toggle skill drops its status for free instead of casting`() {
    val caster = world.spawnCaster()
    every { statusEffects.cancelByBearer(any(), caster, StatusEffectId.HIDDEN.id) } returns true

    handlerFor(caster, skill(castTime = 0f, script = "HideToggle"), HideToggle()).handle(world, activate(world.spawnCaster()))

    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `an instant skill resolves at once and puts up no cast bar`() {
    val caster = world.spawnCaster()
    val target = world.spawnCaster()
    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(target))

    assertFalse(world.has(caster, Casting::class), "a skill with no cast time must not attach a cast bar")
    verify(exactly = 1) {
      skillExecution.execute(any(), caster, SKILL_ID, 1, target, null, tellCaster = true)
    }
  }

  @Test
  fun `a channelled skill puts up a cast bar and resolves nothing yet`() {
    val caster = world.spawnCaster()
    handlerFor(caster, skill(castTime = 2f)).handle(world, activate(world.spawnCaster()))

    assertTrue(world.has(caster, Casting::class), "a skill with a cast time is resolved by CastingSystem later")
    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `an instant skill ends the cast that is running`() {
    val caster = world.spawnCaster()
    val target = world.spawnCaster()
    handlerFor(caster, skill(castTime = 2f)).handle(world, activate(target))

    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(target))

    assertFalse(world.has(caster, Casting::class))
  }

  @Test
  fun `a cast ends the walk under way on the tile being stepped onto`() {
    val caster = world.spawnCaster()
    val walk = world.add(caster, Path(eastwards(tiles = 6)))

    handlerFor(caster, skill(castTime = 2f)).handle(world, activate(world.spawnCaster()))

    assertEquals(eastwards(tiles = 1), walk.path)
  }

  @Test
  fun `a player's walk ends no earlier than where the client may already be`() {
    val caster = world.spawnCaster()
    world.add(caster, Speed(5f))
    val walk = world.add(caster, Path(eastwards(tiles = 6)))
    walk.answer(click = 1)

    handlerFor(caster, skill(castTime = 2f)).handle(world, activate(world.spawnCaster()))

    assertEquals(eastwards(tiles = 3), walk.path, "0.4 s at 5 tiles a second past the tile being stepped onto")
  }

  @Test
  fun `neither an instant skill nor a cast under Free Cast stops the walk`() {
    val target = world.spawnCaster()
    val instant = world.spawnCaster()
    val instantWalk = world.add(instant, Path(eastwards(tiles = 6)))
    val free = world.spawnCaster()
    world.add(free, CombatStats(CombatValues.OBJECT_BASELINE.copy(castMovePercent = 20)))
    val freeWalk = world.add(free, Path(eastwards(tiles = 6)))

    handlerFor(instant, skill(castTime = 0f)).handle(world, activate(target))
    handlerFor(free, skill(castTime = 2f)).handle(world, activate(target))

    assertEquals(eastwards(tiles = 6), instantWalk.path)
    assertTrue(world.has(free, Casting::class))
    assertEquals(eastwards(tiles = 6), freeWalk.path)
  }

  private fun eastwards(tiles: Long): MutableList<Vec3L> {
    return (1L..tiles).map { Vec3L(it, 0, 0) }.toMutableList()
  }

  @Test
  fun `a cast carries the ground its script hits at the level cast`() {
    val caster = world.spawnCaster(knownLevel = 3)
    val skill = skill(castTime = 2f, targetType = SkillTargetType.GROUND, script = "AreaScript")

    handlerFor(caster, skill, AreaScript()).handle(world, activate(NO_TARGET, skillLevel = 3))

    assertEquals(SkillArea(tiles = 3), world.get(caster, Casting::class)?.area)
  }

  @Test
  fun `a cast time reduction shortens the cast bar, but never below a fifth`() {
    val quick = world.spawnCaster()
    world.add(quick, CombatStats(CombatValues.OBJECT_BASELINE.copy(castTimeReduction = 25)))
    val instant = world.spawnCaster()
    world.add(instant, CombatStats(CombatValues.OBJECT_BASELINE.copy(castTimeReduction = 150)))
    // Not the caster itself: nothing may harm itself, so an enemy skill on oneself is refused before it casts.
    val dummy = world.spawnCaster()

    handlerFor(quick, skill(castTime = 2f)).handle(world, activate(dummy))
    handlerFor(instant, skill(castTime = 2f)).handle(world, activate(dummy))

    // The baseline's 1 WIL takes a hair more off: 2 s x (1 - 1/150) x 0.75.
    assertEquals(1.49f, world.get(quick, Casting::class)!!.totalSeconds, 0.001f)
    assertEquals(0.4f, world.get(instant, Casting::class)?.totalSeconds)
  }

  @Test
  fun `a cast bar spends Suffragium and an instant cast keeps it`() {
    val caster = world.spawnCaster()
    val dummy = world.spawnCaster()

    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(dummy))
    verify(exactly = 0) { statusEffects.removeEffect(any(), caster, StatusEffectId.SUFFRAGIUM.id, any()) }

    handlerFor(caster, skill(castTime = 2f)).handle(world, activate(dummy))
    verify(exactly = 1) { statusEffects.removeEffect(any(), caster, StatusEffectId.SUFFRAGIUM.id, RemovalReason.CANCELLED) }
  }

  @Test
  fun `activating a skill aborts a pending logout`() {
    val caster = world.spawnCaster()
    world.add(caster, LogoutIntent())

    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(caster))

    assertFalse(world.has(caster, LogoutIntent::class), "casting is player activity and cancels a logout")
  }

  @Test
  fun `a skill the caster has not learned is refused`() {
    val caster = world.spawnCaster(knownLevel = 0)
    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(caster))

    assertFalse(world.has(caster, Casting::class))
    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  /** An unlearned skill counts as level 0, so asking for level 0 used to pass the "known at this level" check. */
  @Test
  fun `an unlearned skill cast at level zero is refused`() {
    val caster = world.spawnCaster(knownLevel = 0)

    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(caster, skillLevel = 0))

    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `a negative skill level is refused`() {
    val caster = world.spawnCaster(knownLevel = 1)

    handlerFor(caster, skill(castTime = 0f)).handle(world, activate(caster, skillLevel = -1))

    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `a ground skill is cast at the position even when an entity was sent`() {
    val caster = world.spawnCaster()

    handlerFor(caster, skill(castTime = 0f, targetType = SkillTargetType.GROUND)).handle(world, activate(caster))

    verify(exactly = 1) { skillExecution.execute(any(), caster, SKILL_ID, 1, null, Vec3L.ZERO, tellCaster = true) }
  }

  @Test
  fun `an enemy skill without a target is refused`() {
    val caster = world.spawnCaster()

    handlerFor(caster, skill(castTime = 0f, targetType = SkillTargetType.ENEMY)).handle(world, activate(NO_TARGET))

    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `an enemy skill aimed at a warded player is refused with the ward`() {
    val caster = world.spawnCaster().also { world.ownByPlayer(it) }
    val warded = world.spawnCaster().also { world.wardPlayer(it) }

    handlerFor(caster, skill(castTime = 0f, targetType = SkillTargetType.ENEMY)).handle(world, activate(warded))

    verify(exactly = 0) { skillExecution.execute(any(), any(), any(), any(), any(), any(), any(), any()) }
    verify { messages.sendToPlayer(ACCOUNT_ID, OperationErrorSMSG(OpError.COMBAT_TARGET_WARDED)) }
  }

  /** The Skills window's "Use" button sends no target, and a friendly skill used that way means the caster. */
  @Test
  fun `a friendly skill without a target is cast on the caster`() {
    val caster = world.spawnCaster()

    handlerFor(caster, skill(castTime = 0f, targetType = SkillTargetType.FRIENDLY)).handle(world, activate(NO_TARGET))

    verify(exactly = 1) { skillExecution.execute(any(), caster, SKILL_ID, 1, caster, null, tellCaster = true) }
  }

  private fun activate(target: EntityId, skillLevel: Int = 1) = ActivateSkillCMSG(
    playerId = ACCOUNT_ID,
    attackId = SKILL_ID,
    skillLevel = skillLevel,
    targetPosition = Vec3L.ZERO,
    targetEntityId = target
  )

  /** [script] names `TestScript`, the simple name a `SkillStrategyFactory` keys the test script under. */
  private fun skill(castTime: Float, targetType: SkillTargetType = SkillTargetType.ENEMY, script: String = "TestScript") = Skill(
    id = SKILL_ID,
    identifier = "TEST_SKILL",
    strength = null,
    script = script,
    manaCost = 0,
    range = 100,
    targetType = targetType,
    needsLineOfSight = false,
    castTime = castTime,
    requiredLevel = 0
  )

  private fun World.spawnCaster(knownLevel: Int = 1): EntityId = createEntity { id ->
    add(id, Position(0, 0, 0))
    add(id, KnownSkills(mutableMapOf(SKILL_ID to knownLevel)))
  }

  private companion object {
    const val ACCOUNT_ID = 1L
    const val SKILL_ID = 1L
    const val NO_TARGET = 0L
  }
}
