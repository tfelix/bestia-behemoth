package net.bestia.zone.casting

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import net.bestia.zone.battle.ActionReactions
import net.bestia.zone.battle.status.EntityAction
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.battle.BattleContextFactory
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.battle.damage.HitDamage
import net.bestia.zone.battle.damage.SkillFxSMSG
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.skill.Channel
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.BattleContextFixture
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillMechanics
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaEmission
import net.bestia.zone.prop.PropPromotionService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.skill.skillIdsOf
import net.bestia.zone.battle.FixedRandom
import net.bestia.zone.casting.plagiarism.PlagiarizedSkill
import net.bestia.zone.casting.plagiarism.Plagiarism
import net.bestia.zone.casting.scripts.bestia.BestiaAreaSkill
import net.bestia.zone.casting.scripts.bestia.BestiaHealSkill
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.tree.MasterSkillTreeNode
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class SkillExecutionServiceTest {

  /** Records what it was asked to do and reports whether it ran, since resolution has no return value. */
  private class TestScript(
    private val result: Damage? = null,
    private val possible: Boolean = true,
    override val isReportedAsAction: Boolean = true,
    private val body: (SkillContext) -> Unit = {},
  ) : SkillStrategy {
    var casts = 0
      private set

    override fun isCastPossible(ctx: SkillContext) = possible

    override fun execute(ctx: SkillContext): Damage? {
      casts++
      body(ctx)

      return result
    }
  }

  private val world = testWorld()

  private val clock = SteppedClock()

  private val propPromotion = PropPromotionService(mockk(relaxed = true))

  @Test
  fun `a resolved cast lands its number on the target`() {
    val script = TestScript(result = HitDamage(42))
    val caster = world.spawnFighter()
    val target = world.spawnFighter()

    serviceFor(script).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(1, script.casts)
    assertEquals(42, world.stagedDamageOn(target))
  }

  @Test
  fun `a spell that strikes a master with Plagiarism is copied, and casting the copy uses it up`() {
    val script = TestScript(result = HitDamage(3))
    val plagiarism = Plagiarism(
      skillIdsOf(SkillId.M_PLAGIARISM to PLAGIARISM_ID),
      MasterSkillTreeRegistry().apply { load(listOf(MasterSkillTreeNode(SKILL_ID, "TEST_SKILL", 5, "SCHOLAR"))) },
      mockk(relaxed = true),
      random = FixedRandom(0f),
    )
    val service = service(skill(script = "TestScript"), SkillStrategyFactory(listOf(script)), plagiarism)
    val foe = world.spawnFighter()
    val assassin = world.spawnFighter().also { world.add(it, KnownSkills(mutableMapOf(PLAGIARISM_ID to 5))) }

    service.executeNow(world, foe, SKILL_ID, 3, assassin, null)
    assertEquals(3, plagiarism.grantedLevel(world, assassin, SKILL_ID))

    service.executeNow(world, assassin, SKILL_ID, 3, foe, null)
    assertFalse(world.has(assassin, PlagiarizedSkill::class))
  }

  @Test
  fun `no spell reaches a wearer of Slag Shell`() {
    val script = TestScript(result = HitDamage(42))
    val caster = world.spawnFighter()
    val target = world.spawnFighter()
    val values = world.getOrThrow(target, CombatStats::class).values
    world.add(target, CombatStats(values.copy(untargetableBySpells = true)))

    serviceFor(script).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(0, script.casts)
  }

  @Test
  fun `a script that refuses the cast spends nothing`() {
    val script = TestScript(result = HitDamage(42), possible = false)
    val caster = world.spawnFighter(mana = 100)
    val target = world.spawnFighter()

    serviceFor(script, manaCost = 30).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(0, script.casts)
    assertEquals(100, world.manaOf(caster), "a refused cast must not be charged for")
    assertEquals(0, world.stagedDamageOn(target))
  }

  @Test
  fun `a ground cast beyond the skill's range fizzles, costs nothing and tells its player`() {
    val script = TestScript()
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter(mana = 100)
    world.add(caster, Account(ACCOUNT_ID))
    val service = service(
      skill(manaCost = 30, range = 5, targetType = SkillTargetType.AOE_GROUND),
      SkillStrategyFactory(listOf(script)),
      messages = messages,
    )

    service.execute(world, caster, SKILL_ID, 1, null, Vec3L(60, 0, 0), tellCaster = true)
    world.tick(0f)

    assertEquals(0, script.casts)
    assertEquals(100, world.manaOf(caster))
    verify(exactly = 1) { messages.sendToPlayer(ACCOUNT_ID, OperationErrorSMSG(OpError.SKILL_OUT_OF_REACH)) }

    service.executeNow(world, caster, SKILL_ID, 1, null, Vec3L(5, 0, 0))
    assertEquals(1, script.casts)
  }

  @Test
  fun `a cast that takes effect is shown once, before its script runs`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    val target = world.spawnFighter(at = Vec3L(4, 0, 0))
    val shown = resolved(caster, target, at = Vec3L(4, 0, 0))
    val script = TestScript(result = HitDamage(42)) {
      verify(exactly = 1) { messages.sendToObserversOf(world, caster, shown) }
    }

    service(skill(), SkillStrategyFactory(listOf(script)), messages = messages)
      .executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(42, world.stagedDamageOn(target), "the check inside the script failed the cast")
    verify(exactly = 1) { messages.sendToObserversOf(any(), any(), ofType<SkillFxSMSG>()) }
    verifyOrder {
      messages.sendToObserversOf(world, caster, shown)
      messages.sendToObserversOf(world, target, ofType<DamageEntitySMSG>())
    }
  }

  @Test
  fun `a beat of a channel is shown as a strike and not as another cast`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    val service = service(
      skill(script = "BestiaAreaSkill", targetType = SkillTargetType.AOE_GROUND),
      SkillStrategyFactory(listOf(BestiaAreaSkill(LineOfSightService()))),
      messages = messages
    )

    service.channelTick(world, caster, Channel(SKILL_ID, 1, null, Vec3L(5, 0, 0), intervalSeconds = 1f, totalSeconds = 3f))

    val strike = resolved(caster, null, at = Vec3L(5, 0, 0)).copy(moment = SkillFxSMSG.Moment.STRUCK)
    verify(exactly = 1) { messages.sendToObserversOf(world, caster, strike) }
    verify(exactly = 1) { messages.sendToObserversOf(any(), any(), any()) }
  }

  @Test
  fun `a free cast is shown too, at the ground it was aimed at`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    val service = service(
      skill(targetType = SkillTargetType.AOE_GROUND), SkillStrategyFactory(listOf(TestScript())), messages = messages
    )

    service.executeFree(world, caster, SKILL_ID, 1, null, Vec3L(5, 2, 0))
    world.tick(0f)

    verify(exactly = 1) { messages.sendToObserversOf(world, caster, resolved(caster, null, at = Vec3L(5, 2, 0))) }
  }

  @Test
  fun `a refused cast shows nothing`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter(mana = 5)
    val target = world.spawnFighter()
    val impossible = SkillStrategyFactory(listOf(TestScript(possible = false)))
    val possible = SkillStrategyFactory(listOf(TestScript()))

    service(skill(), impossible, messages = messages).executeNow(world, caster, SKILL_ID, 1, target, null)
    service(skill(manaCost = 30), possible, messages = messages).executeNow(world, caster, SKILL_ID, 1, target, null)

    verify(exactly = 0) { messages.sendToObserversOf(any(), any(), any()) }
  }

  @Test
  fun `a heal aimed at a foe is shown on its caster`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    val foe = world.spawnFighter(at = Vec3L(4, 0, 0)).also {
      world.add(it, Health(current = 100, max = 100))
      world.add(it, Master(masterId = 1L))
    }
    val heal = skill(script = "BestiaHealSkill", targetType = SkillTargetType.FRIENDLY)

    service(heal, SkillStrategyFactory(listOf(BestiaHealSkill())), messages = messages)
      .executeNow(world, caster, SKILL_ID, 1, foe, null)

    verify(exactly = 1) { messages.sendToObserversOf(world, caster, resolved(caster, caster, at = Vec3L(1, 0, 0))) }
  }

  @Test
  fun `a friendly skill is shown on whom it was cast at, one without a range on its caster`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    val friend = world.spawnFighter(at = Vec3L(4, 0, 0))
    val strategies = SkillStrategyFactory(listOf(TestScript()))

    service(skill(targetType = SkillTargetType.FRIENDLY), strategies, messages = messages)
      .executeNow(world, caster, SKILL_ID, 1, friend, null)
    service(skill(range = 0, targetType = SkillTargetType.FRIENDLY), strategies, messages = messages)
      .executeNow(world, caster, SKILL_ID, 1, friend, null)

    verifyOrder {
      messages.sendToObserversOf(world, caster, resolved(caster, friend, at = Vec3L(4, 0, 0)))
      messages.sendToObserversOf(world, caster, resolved(caster, caster, at = Vec3L(1, 0, 0)))
    }
  }

  @Test
  fun `a burst around its caster is shown where the caster stands`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    val burst = skill(targetType = SkillTargetType.AOE_GROUND).apply { mechanics = SkillMechanics(selfCentred = true) }

    service(burst, SkillStrategyFactory(listOf(TestScript())), messages = messages)
      .executeNow(world, caster, SKILL_ID, 1, null, Vec3L(5, 0, 0))

    verify(exactly = 1) { messages.sendToObserversOf(world, caster, resolved(caster, null, at = Vec3L(1, 0, 0))) }
  }

  @Test
  fun `a caster who cannot pay never reaches the script`() {
    val script = TestScript(result = HitDamage(42))
    val caster = world.spawnFighter(mana = 5)
    val target = world.spawnFighter()

    serviceFor(script, manaCost = 30).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(0, script.casts)
    assertEquals(5, world.manaOf(caster))
  }

  @Test
  fun `a paid cast releases what it cost into the air, a refused one nothing`() {
    val emission = mockk<ManaEmission>(relaxed = true)
    val caster = world.spawnFighter(mana = 100)
    val target = world.spawnFighter()

    serviceFor(TestScript(result = HitDamage(1)), manaCost = 30, manaEmission = emission)
      .executeNow(world, caster, SKILL_ID, 1, target, null)
    serviceFor(TestScript(result = HitDamage(1), possible = false), manaCost = 30, manaEmission = emission)
      .executeNow(world, caster, SKILL_ID, 1, target, null)

    verify(exactly = 1) { emission.onCast(any(), 30) }
  }

  @Test
  fun `a free cast resolves without mana and leaves no cooldown`() {
    val script = TestScript(result = HitDamage(5))
    val caster = world.spawnFighter(mana = 5)
    val target = world.spawnFighter()
    val service = serviceFor(script, manaCost = 30, cooldown = 10f)

    service.executeFree(world, caster, SKILL_ID, 1, target, null)
    world.tick(0f)

    assertEquals(1, script.casts)
    assertEquals(5, world.manaOf(caster))
    assertEquals(5, world.stagedDamageOn(target))
    assertTrue(service.isReady(world, caster, SKILL_ID))
  }

  @Test
  fun `a free cast still fizzles when the script finds it impossible`() {
    val script = TestScript(result = HitDamage(5), possible = false)
    val caster = world.spawnFighter()
    val target = world.spawnFighter()

    serviceFor(script).executeFree(world, caster, SKILL_ID, 1, target, null)
    world.tick(0f)

    assertEquals(0, script.casts)
  }

  @Test
  fun `a resolved cast is charged exactly once`() {
    val script = TestScript(result = HitDamage(1))
    val caster = world.spawnFighter(mana = 100)
    val target = world.spawnFighter()

    serviceFor(script, manaCost = 30).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(70, world.manaOf(caster))
  }

  @Test
  fun `two casts on the same target add up rather than replacing each other`() {
    // The reason the old implementation needed `world.defer`: off the tick thread each modify scope holds the
    // lock outright, so the get-or-create on the IncomingDamage component is atomic and both hits survive.
    val script = TestScript(result = HitDamage(10))
    val caster = world.spawnFighter()
    val target = world.spawnFighter()
    val service = serviceFor(script)

    service.executeNow(world, caster, SKILL_ID, 1, target, null)
    service.executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(20, world.stagedDamageOn(target))
  }

  @Test
  fun `a script that overruns its budget fizzles the cast rather than the server`() {
    val runaway = TestScript(body = { ctx -> repeat(1_000) { ctx.world.positionOf(ctx.casterId) } })
    val caster = world.spawnFighter()
    val target = world.spawnFighter()

    // Throwing out of here would kill the AsyncJobExecutor worker in production, so the test is that it does
    // not throw at all.
    serviceFor(runaway).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(1, runaway.casts)
    assertEquals(0, world.stagedDamageOn(target), "the number is never applied once the script was cut off")
  }

  @Test
  fun `a cast that is cut off halfway cools down like any other`() {
    val runaway = TestScript(body = { ctx -> repeat(1_000) { ctx.world.positionOf(ctx.casterId) } })
    val caster = world.spawnFighter()
    val service = serviceFor(runaway, cooldown = 4f)

    service.executeNow(world, caster, SKILL_ID, 1, world.spawnFighter(), null)

    assertFalse(service.isReady(world, caster, SKILL_ID))
  }

  @Test
  fun `a skill with no script implementation is ignored rather than throwing`() {
    val caster = world.spawnFighter()
    val target = world.spawnFighter()
    val service = service(skill(script = "NotImplemented"), strategies = SkillStrategyFactory(emptyList()))

    service.executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(0, world.stagedDamageOn(target))
  }

  @Test
  fun `a skill id that is not in the catalogue is ignored rather than throwing`() {
    val caster = world.spawnFighter()
    val repository = mockk<SkillRepository>()
    every { repository.findAll() } returns emptyList()

    val service = SkillExecutionService(
      repository,
      SkillStrategyFactory(emptyList()),
      contextFactory(),
      SkillCooldownService(clock),
    ).also { it.warmUp() }

    service.executeNow(world, caster, 9999L, 1, null, Vec3L(1, 0, 0))

    assertFalse(world.has(caster, IncomingDamage::class))
  }

  @Test
  fun `a ground cast resolves with no target to put a number on`() {
    val script = TestScript(result = HitDamage(7))
    val caster = world.spawnFighter()

    serviceFor(script).executeNow(world, caster, SKILL_ID, 1, null, Vec3L(2, 0, 0))

    assertEquals(1, script.casts, "a ground cast still runs; it just has nothing to show the number on")
  }

  @Test
  fun `the script sees the level the cast was activated at`() {
    var seen = 0
    val script = TestScript(body = { seen = it.skillLevel })
    val caster = world.spawnFighter()
    val target = world.spawnFighter()

    serviceFor(script).executeNow(world, caster, SKILL_ID, 7, target, null)

    assertEquals(7, seen)
  }

  @Test
  fun `the script is given a world it can actually read`() {
    val at = Vec3L(4, 0, 0)
    var seen: Vec3L? = null
    val script = TestScript(body = { seen = it.world.positionOf(it.casterId) })
    val caster = world.spawnFighter(at = at)
    val target = world.spawnFighter()

    serviceFor(script).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(at, seen)
    assertTrue(script.casts == 1)
  }

  @Test
  fun `a skill cooling down fizzles until its cooldown has passed`() {
    val script = TestScript(result = HitDamage(1))
    val caster = world.spawnFighter()
    val target = world.spawnFighter()
    val service = serviceFor(script, cooldown = 4f)

    service.executeNow(world, caster, SKILL_ID, 1, target, null)
    clock.advanceSeconds(3)
    assertFalse(service.isReady(world, caster, SKILL_ID))
    service.executeNow(world, caster, SKILL_ID, 1, target, null)
    clock.advanceSeconds(1)
    service.executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(2, script.casts, "the cast inside the cooldown must not resolve")
  }

  @Test
  fun `a cast is reported as an action before its effect lands`() {
    // A skill that hides its caster must not be undone by its own cast: concealment ends on any action.
    val order = mutableListOf<String>()
    val reactions = object : ActionReactions {
      override fun notifyActed(world: World, entityId: EntityId, action: EntityAction) {
        order += "acted"
      }
    }
    val script = TestScript(body = { order += "effect" })
    val caster = world.spawnFighter()
    val target = world.spawnFighter()
    val skill = skill(script = "TestScript")
    val repository = mockk<SkillRepository>()
    every { repository.findAll() } returns listOf(skill)
    val service = SkillExecutionService(
      repository, SkillStrategyFactory(listOf(script)), contextFactory(), SkillCooldownService(clock),
      actionReactions = reactions
    ).also { it.warmUp() }

    service.executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(listOf("acted", "effect"), order)
  }

  @Test
  fun `a cast that leaves its caster hidden is not reported as an action`() {
    val reported = mutableListOf<EntityAction>()
    val script = TestScript(isReportedAsAction = false)
    val caster = world.spawnFighter()
    val target = world.spawnFighter()
    val repository = mockk<SkillRepository>()
    every { repository.findAll() } returns listOf(skill(script = "TestScript"))
    val service = SkillExecutionService(
      repository, SkillStrategyFactory(listOf(script)), contextFactory(), SkillCooldownService(clock),
      actionReactions = { _, _, action -> reported += action }
    ).also { it.warmUp() }

    service.executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(1, script.casts)
    assertEquals(emptyList<EntityAction>(), reported)
  }

  @Test
  fun `the choice sent with a cast reaches the script`() {
    var seen: List<Long>? = null
    val script = TestScript(body = { seen = it.args })
    val caster = world.spawnFighter()
    val target = world.spawnFighter()

    serviceFor(script).run {
      execute(world, caster, SKILL_ID, 1, target, null, args = listOf(3L, 42L))
      world.tick(0f)
    }

    assertEquals(listOf(3L, 42L), seen)
  }

  @Test
  fun `a script's level table decides mana and cooldown`() {
    val script = LevelledScript()
    val caster = world.spawnFighter(mana = 100)
    val target = world.spawnFighter()
    val service = serviceFor(script)

    service.executeNow(world, caster, SKILL_ID, 3, target, null)

    assertEquals(70, world.manaOf(caster), "level 3 costs 10 mana per level")
    clock.advanceSeconds(5)
    assertFalse(service.isReady(world, caster, SKILL_ID), "level 3 cools down for 6 seconds")
    clock.advanceSeconds(1)
    assertTrue(service.isReady(world, caster, SKILL_ID))
  }

  @Test
  fun `a cast it cannot pay stamina for fizzles and spends no mana`() {
    val script = LevelledScript(staminaCost = 50)
    val caster = world.spawnFighter(mana = 100, stamina = 20)
    val target = world.spawnFighter()

    serviceFor(script).executeNow(world, caster, SKILL_ID, 1, target, null)

    assertEquals(0, script.casts)
    assertEquals(100, world.manaOf(caster), "mana and stamina are paid together or not at all")
    assertEquals(20, world.get(caster, Stamina::class)?.current)
  }

  @Test
  fun `the owner is told how long a cast skill recovers`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    world.add(caster, Account(accountId = 7L))
    val cooldowns = SkillCooldownService(clock, messages)

    cooldowns.start(world, caster, SKILL_ID, seconds = 2.5f)

    verify { messages.sendToPlayer(7L, SkillCooldownSMSG(caster, SKILL_ID, 2500L)) }
  }

  @Test
  fun `cooldown recovery makes a cooldown run out sooner`() {
    val messages = mockk<OutMessageProcessor>(relaxed = true)
    val caster = world.spawnFighter()
    world.add(caster, Account(accountId = 7L))
    val stats = world.get(caster, CombatStats::class)!!
    stats.values = stats.values.copy(cooldownRecoveryPercent = 25)

    SkillCooldownService(clock, messages).start(world, caster, SKILL_ID, seconds = 2.5f)

    verify { messages.sendToPlayer(7L, SkillCooldownSMSG(caster, SKILL_ID, 2000L)) }
  }

  /** Costs 10 mana and cools down 2 seconds per level, the way a master skill's own table does. */
  private class LevelledScript(private val staminaCost: Int = 0) : SkillStrategy {
    var casts = 0
      private set

    override fun costOf(skill: Skill, level: Int) = SkillLevelCost.of(skill).copy(
      manaCost = 10 * level,
      staminaCost = staminaCost,
      cooldownSeconds = 2f * level,
    )

    override fun isCastPossible(ctx: SkillContext) = true

    override fun execute(ctx: SkillContext): Damage? {
      casts++

      return null
    }
  }

  private fun serviceFor(
    script: SkillStrategy,
    manaCost: Int = 0,
    cooldown: Float = 0f,
    manaEmission: ManaEmission? = null,
  ) = service(
    skill(manaCost = manaCost, script = script::class.simpleName!!, cooldown = cooldown),
    SkillStrategyFactory(listOf(script)),
    manaEmission = manaEmission,
  )

  private fun service(
    skill: Skill,
    strategies: SkillStrategyFactory,
    plagiarism: Plagiarism? = null,
    manaEmission: ManaEmission? = null,
    messages: OutMessageProcessor? = null,
  ): SkillExecutionService {
    val repository = mockk<SkillRepository>()
    every { repository.findAll() } returns listOf(skill)

    return SkillExecutionService(
      repository, strategies, contextFactory(plagiarism, messages), SkillCooldownService(clock), plagiarism = plagiarism,
      manaEmission = manaEmission, messages = messages,
    ).also { it.warmUp() }
  }

  /** Resolution is posted to the tick thread; a tick runs it. */
  private fun SkillExecutionService.executeNow(
    world: EcsWorld,
    casterId: EntityId,
    skillId: Long,
    skillLevel: Int,
    targetEntityId: EntityId?,
    targetPosition: Vec3L?,
  ) {
    execute(world, casterId, skillId, skillLevel, targetEntityId, targetPosition)
    world.tick(0f)
  }

  private fun contextFactory(plagiarism: Plagiarism? = null, messages: OutMessageProcessor? = null) = SkillContextFactory(
    BattleContextFactory(propPromotion),
    SkillWorldServices(
      aoi = mockk(relaxed = true),
      structures = mockk(relaxed = true),
      areaEffectSpawner = mockk(relaxed = true),
      groundFire = mockk(relaxed = true),
      statusEffects = mockk(relaxed = true),
      messages = messages ?: mockk(relaxed = true),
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
      plagiarism = plagiarism,
    ),
    // A tight op budget so the runaway case is reached in a few hundred calls rather than the production 64.
    SkillExecutionConfig(worldOpsPerCast = 16, maxQueryResults = 8, maxMillisPerCast = 60_000)
  )

  /** [script] defaults to `TestScript`, the simple name a `SkillStrategyFactory` keys the test script under. */
  private fun skill(
    manaCost: Int = 0,
    script: String = "TestScript",
    cooldown: Float = 0f,
    range: Int = 100,
    targetType: SkillTargetType = SkillTargetType.ENEMY,
  ) = Skill(
    id = SKILL_ID,
    identifier = "TEST_SKILL",
    strength = null,
    script = script,
    manaCost = manaCost,
    range = range,
    targetType = targetType,
    aoeRadius = if (targetType == SkillTargetType.AOE_GROUND) 1.0 else null,
    needsLineOfSight = false,
    requiredLevel = 0,
    cooldown = cooldown
  )

  private fun World.spawnFighter(mana: Int = 0, stamina: Int = 0, at: Vec3L = Vec3L(1, 0, 0)): EntityId = createEntity { id ->
    add(id, Position.fromVec3(at))
    add(id, BattleContextFixture.combatStats())
    if (mana > 0) add(id, Mana(mana, mana))
    if (stamina > 0) add(id, Stamina(stamina, stamina))
  }

  private fun World.manaOf(id: EntityId): Int = get(id, Mana::class)?.current ?: 0

  private fun World.stagedDamageOn(id: EntityId): Int = get(id, IncomingDamage::class)?.total() ?: 0

  private fun resolved(caster: EntityId, target: EntityId?, at: Vec3L): SkillFxSMSG {
    return SkillFxSMSG(caster, SKILL_ID, skillLevel = 1, target, at, SkillFxSMSG.Moment.RESOLVED)
  }

  private class SteppedClock(private var now: Instant = Instant.EPOCH) : Clock() {
    fun advanceSeconds(seconds: Long) {
      now = now.plusSeconds(seconds)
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
    const val SKILL_ID = 1L
    const val PLAGIARISM_ID = 126L
    const val ACCOUNT_ID = 9L
  }
}
