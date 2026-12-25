package net.bestia.zone.casting

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.HitForm
import net.bestia.zone.battle.damage.HitKind
import net.bestia.zone.battle.damage.SkillFxSMSG
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.movement.ecs.Facing
import net.bestia.zone.battle.status.RemovalReason
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.ActionGuard
import net.bestia.zone.battle.ActionReactions
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.mark.HuntersMarks
import net.bestia.zone.battle.ecs.skill.Channel
import net.bestia.zone.battle.status.ActionLock
import net.bestia.zone.battle.status.EntityAction
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.plagiarism.Plagiarism
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.casting.essence.EssenceSkillCost
import net.bestia.zone.casting.essence.NineTails
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaEmission
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves an activated skill: builds the context, runs the script, applies whatever number came back.
 * The single place a skill takes effect, whether it fired instantly or at the end of a channelled cast.
 *
 * ### Skills resolve on the tick thread, between ticks
 *
 * [execute] posts the resolution to the tick thread and returns. That is what lets a script query and spawn
 * and do relational work itself, instead of returning a spec for this service to enact. It runs between
 * ticks, where `World.iterating` is false, so structural changes apply immediately and a get-or-create on
 * the target's `IncomingDamage` component is atomic against every other caster. Casts resolve in the order they
 * were posted. [SkillBudget] bounds how long one cast may hold the tick.
 *
 * ### What is still checked here rather than in the script
 *
 * Mana, cooldown and liveness, because every skill pays them the same way. Everything else - who may be targeted,
 * what the skill does, what it leaves behind - is the script's.
 */
@Service
class SkillExecutionService(
  private val skillRepository: SkillRepository,
  private val skillStrategyFactory: SkillStrategyFactory,
  private val skillContextFactory: SkillContextFactory,
  private val cooldowns: SkillCooldownService,
  private val actionGuard: ActionGuard = ActionGuard(),
  private val actionReactions: ActionReactions = ActionReactions.NONE,
  private val reagents: ReagentPayment? = null,
  private val statusEffects: StatusEffectService? = null,
  private val groundWards: GroundWards? = null,
  private val plagiarism: Plagiarism? = null,
  private val manaEmission: ManaEmission? = null,
  private val messages: OutMessageProcessor? = null,
) {

  /** Skills never change after the import, and resolution runs on the tick, so they are read once at boot. */
  private val skillCache = ConcurrentHashMap<Long, Skill>()

  /** Loads the whole skill catalogue; called at boot, after the importer. */
  fun warmUp() {
    skillRepository.findAll().forEach { skillCache[it.id] = it }
  }

  /** The catalogue row for [skillId], from memory, or null for an id the catalogue does not know. */
  fun skillOf(skillId: Long): Skill? {
    return skillCache[skillId]
  }

  /** Whether [casterId] may use [skillId] now; false for a skill the catalogue does not know. */
  fun isReady(world: World, casterId: EntityId, skillId: Long): Boolean {
    val skill = skillOf(skillId) ?: return false

    return cooldowns.isReady(world, casterId, skill.id)
  }

  /**
   * Whether a cast begun now would take effect, for an AI that has to decide before it commits to one. The same is
   * checked again when the cast resolves.
   */
  fun canCast(
    world: World,
    casterId: EntityId,
    skillId: Long,
    skillLevel: Int,
    targetEntityId: EntityId?,
    targetPosition: Vec3L?,
  ): Boolean {
    val skill = skillOf(skillId) ?: return false
    if (!cooldowns.isReady(world, casterId, skillId)) return false
    if (actionGuard.refuses(world, casterId, ActionLock.CAST)) return false
    if (refusalByTarget(world, casterId, skill, targetEntityId) != null) return false

    val strategy = strategyOf(skill) ?: return false
    val cost = costFor(world, casterId, strategy, skill, skillLevel)
    if (!canPay(world, casterId, cost)) return false

    val ctx = skillContextFactory.create(world, casterId, skill, skillLevel, targetEntityId, targetPosition, cost)
      ?: return false

    return isInReach(ctx) && strategy.isCastPossible(ctx)
  }

  /** See [SkillStrategy.strengthOf]; 0 for a skill that cannot be cast at all. */
  fun strengthOf(world: World, casterId: EntityId, skillId: Long, skillLevel: Int, targetEntityId: EntityId): Float {
    val skill = skillOf(skillId) ?: return 0f
    val strategy = strategyOf(skill) ?: return 0f
    val cost = costFor(world, casterId, strategy, skill, skillLevel)
    val ctx = skillContextFactory.create(world, casterId, skill, skillLevel, targetEntityId, targetPosition = null, cost)
      ?: return 0f

    return strategy.strengthOf(ctx)
  }

  /**
   * Queues [skillId] for resolution on the tick thread and returns immediately, from any thread.
   *
   * @param tellCaster whether the caster's player is told when the cast comes to nothing. False for an AI's cast,
   *   which nobody is waiting for.
   */
  fun execute(
    world: World,
    casterId: EntityId,
    skillId: Long,
    skillLevel: Int,
    targetEntityId: EntityId?,
    targetPosition: Vec3L?,
    args: List<Long> = emptyList(),
    tellCaster: Boolean = false,
  ) {
    world.post {
      val refusal = resolve(world, casterId, skillId, skillLevel, targetEntityId, targetPosition, args, paid = true)
      if (refusal != null && tellCaster) tell(world, casterId, refusal)
    }
  }

  private fun tell(world: World, casterId: EntityId, refusal: OpError) {
    val accountId = world.get(casterId, Account::class)?.accountId ?: return
    messages?.sendToPlayer(accountId, OperationErrorSMSG(refusal))
  }

  /**
   * [execute] for a cast that something else already paid for, like a spell scroll: no mana, stamina, reagent or
   * cooldown. Range, line of sight and the target are checked as for any cast.
   */
  fun executeFree(
    world: World,
    casterId: EntityId,
    skillId: Long,
    skillLevel: Int,
    targetEntityId: EntityId?,
    targetPosition: Vec3L?,
  ) {
    world.post {
      resolve(world, casterId, skillId, skillLevel, targetEntityId, targetPosition, emptyList(), paid = false)
    }
  }

  /** @return why the cast came to nothing, or null when it took effect or there is nothing to tell. */
  private fun resolve(
    world: World,
    casterId: EntityId,
    skillId: Long,
    skillLevel: Int,
    targetEntityId: EntityId?,
    targetPosition: Vec3L?,
    args: List<Long>,
    paid: Boolean,
  ): OpError? {
    val skill = skillOf(skillId)
    if (skill == null) {
      LOG.warn { "Skill $skillId activated by $casterId is not in the catalogue, ignoring" }
      return null
    }

    // A cast that started before a stun is cancelled by it; this catches the AI, which casts without a bar.
    if (actionGuard.refuses(world, casterId, ActionLock.CAST)) {
      LOG.debug { "Skill $skillId by $casterId fizzled: the caster may not cast now" }
      return null
    }

    val strategy = strategyOf(skill) ?: return null

    refusalByTarget(world, casterId, skill, targetEntityId)?.let { refusal ->
      LOG.debug { "Skill $skillId by $casterId fizzled: its target is hidden, or no spell can reach it" }
      return refusal
    }

    val cost = costFor(world, casterId, strategy, skill, skillLevel)
    val ritual = if (paid) RitualBoost.heldBy(world, casterId) else null
    val ctx = skillContextFactory.create(
      world, casterId, skill, skillLevel, targetEntityId, targetPosition, cost, args, ritual
    )
    if (ctx == null) {
      LOG.debug { "Skill $skillId by $casterId fizzled: caster or target no longer resolvable" }
      return OpError.SKILL_FIZZLED
    }

    if (paid && !cooldowns.isReady(world, casterId, skill.id)) {
      LOG.debug { "Skill $skillId by $casterId fizzled: still cooling down" }
      return null
    }

    try {
      // Checked here rather than at activation on purpose: for a channelled skill the caster may have
      // drifted out of range or lost line of sight while casting, which must make the skill fizzle.
      if (!isInReach(ctx)) {
        LOG.debug { "Skill $skillId by $casterId fizzled: ${ctx.aimedAt} is out of its range" }
        return OpError.SKILL_OUT_OF_REACH
      }
      if (!strategy.isCastPossible(ctx)) {
        LOG.debug { "Skill $skillId by $casterId fizzled: the cast is no longer possible" }
        return if (skill.targetType == SkillTargetType.FRIENDLY) OpError.SKILL_FIZZLED else OpError.SKILL_OUT_OF_REACH
      }

      // A ground spell cast into a warded zone fails before anything is paid, unless its Potency wins.
      if (targetPosition != null && groundWards?.blocks(world, targetPosition, ctx.potency) == true) {
        LOG.debug { "Skill $skillId by $casterId fizzled: the ground at $targetPosition is warded" }
        return OpError.SKILL_FIZZLED
      }

      // After the possibility check and before the effect, so a refused cast costs nothing and a
      // resolved one is always paid for.
      if (paid && reagents?.pay(world, casterId, skill.mechanics.reagents) == false) {
        LOG.debug { "Skill $skillId by $casterId fizzled: it lacks one of ${skill.mechanics.reagents.map { it.item }}" }
        return OpError.SKILL_MISSING_REAGENT
      }

      val stamina = reducedStamina(world, casterId, cost)
      if (paid && !ctx.world.payCasterCost(mana = cost.manaCost, stamina = stamina)) {
        LOG.debug { "Skill $skillId by $casterId fizzled: not enough mana or stamina" }
        return OpError.SKILL_NOT_ENOUGH_MANA
      }
      // What a cast spends goes into the air around the caster, whether the spell lands or not.
      if (paid) manaEmission?.onCast(ctx.battle.attacker.position, cost.manaCost)

      val countsNineTails = world.get(casterId, CombatStats::class)?.values?.everyNinthSpellFree == true
      if (paid && countsNineTails && EssenceSkillCost.isSpell(skill)) statusEffects?.let { NineTails.counted(world, casterId, it) }

      // Spent by the cast that is paid for, even if it misses or fails, as the ritual rules say.
      if (ritual != null) {
        statusEffects?.removeEffect(world, casterId, StatusEffectId.RITUAL_CHARGE.id, RemovalReason.CANCELLED)
      }

      // Paid for, and then gone into the rod: a caught spell costs its caster as much as one that landed.
      if (isCaughtByMagicRod(world, skill, casterId, targetEntityId, cost.manaCost)) {
        if (paid) cooldowns.start(world, casterId, skill.id, cost.cooldownSeconds)
        LOG.debug { "Skill $skillId by $casterId was caught by the Magic Rod of $targetEntityId" }
        return null
      }

      // Before the effect lands, so what casting ends - a hiding, a sprint - ends before this cast begins, and a
      // skill that hides its own caster is not undone by its own cast.
      if (strategy.isReportedAsAction) actionReactions.notifyActed(world, casterId, EntityAction.CAST)
      world.get(casterId, Facing::class)?.turnTowards(ctx.battle.attacker.position, ctx.aimedAt)
      // Ahead of the script, so a dash is drawn from where it began and the effect precedes its damage.
      showResolved(world, strategy, ctx)
      // Before the script, so one that is cut off halfway cannot be cast again at once.
      if (paid) cooldowns.start(world, casterId, skill.id, cost.cooldownSeconds)
      val result = strategy.execute(ctx)
      if (paid) plagiarism?.onCast(world, casterId, skill.id, skillLevel)
      startChannel(world, casterId, skill, skillLevel, targetEntityId, targetPosition, args)

      // A skill whose whole effect is a patch of ground, a station or a chart has no number to show, and
      // a ground-targeted one has no entity to show it on.
      if (result != null && targetEntityId != null) {
        ctx.world.apply(targetEntityId, result)
      }

      LOG.trace { "Skill $skillId by $casterId resolved, spending ${cost.manaCost} mana, ${cost.staminaCost} stamina" }
    } catch (e: SkillBudgetExceededException) {
      // Not rolled back: the ECS has no transaction, so whatever the script already did stands. A script
      // that trips this has a bug, and the log is what surfaces it.
      LOG.error(e) { "Skill $skillId (script=${skill.script}) by $casterId overran its execution budget" }
      return OpError.SKILL_FIZZLED
    } catch (e: Exception) {
      LOG.error(e) { "Skill $skillId (script=${skill.script}) by $casterId failed" }
      return OpError.SKILL_FIZZLED
    }

    return null
  }

  private fun strategyOf(skill: Skill): SkillStrategy? {
    return try {
      skillStrategyFactory.getSkillStrategy(skill)
    } catch (e: Exception) {
      LOG.warn(e) { "No usable strategy for skill ${skill.id} (script=${skill.script}), ignoring activation" }
      null
    }
  }

  /** Why [targetEntityId] cannot be aimed at, or null when it can. */
  private fun refusalByTarget(world: World, casterId: EntityId, skill: Skill, targetEntityId: EntityId?): OpError? {
    if (targetEntityId == null || targetEntityId == casterId) return null

    val isConcealed = world.get(targetEntityId, StatusEffects::class)?.isConcealed() == true
    if (isConcealed && !HuntersMarks.seesThrough(world, casterId, targetEntityId)) return OpError.SKILL_OUT_OF_REACH

    val isUntargetable = world.get(targetEntityId, CombatStats::class)?.values?.untargetableBySpells == true
    return if (isUntargetable && isSpell(skill)) OpError.SKILL_FIZZLED else null
  }

  /** An entity without a pool casts for free, as when it pays. */
  private fun canPay(world: World, casterId: EntityId, cost: SkillLevelCost): Boolean {
    val mana = world.get(casterId, Mana::class)?.current ?: Int.MAX_VALUE
    val stamina = world.get(casterId, Stamina::class)?.current ?: Int.MAX_VALUE

    return mana >= cost.manaCost && stamina >= reducedStamina(world, casterId, cost)
  }

  private fun showResolved(world: World, strategy: SkillStrategy, ctx: SkillContext) {
    val target = strategy.landsOn(ctx)
    val isAroundCaster = ctx.skill.mechanics.selfCentred || target == ctx.casterId

    messages?.sendToObserversOf(
      world,
      ctx.casterId,
      SkillFxSMSG(
        sourceEntityId = ctx.casterId,
        skillId = ctx.skillId,
        skillLevel = ctx.skillLevel,
        targetEntityId = target,
        at = if (isAroundCaster) ctx.battle.attacker.position else ctx.aimedAt,
        moment = SkillFxSMSG.Moment.RESOLVED,
      )
    )
  }

  /**
   * Whether the aim lies within the catalogue's range, for the skills whose script does not weigh that itself. An
   * enemy skill's does, because the weapon in hand may decide its reach.
   *
   * A friendly skill aimed at a foe lands on its caster, so it always reaches.
   */
  private fun isInReach(ctx: SkillContext): Boolean {
    val hasRange = (ctx.skill.range ?: 0) > 0
    if (!hasRange || ctx.skill.targetType == SkillTargetType.ENEMY) return true

    val target = ctx.targetEntityId
    if (target != null && (target == ctx.casterId || ctx.world.isFoe(target))) return true

    return ctx.battle.attacker.position.distance(ctx.aimedAt) <= ctx.battle.usedAttack.range
  }

  private fun isCaughtByMagicRod(world: World, skill: Skill, casterId: EntityId, targetId: EntityId?, manaCost: Int): Boolean {
    if (targetId == null || targetId == casterId || skill.targetType != SkillTargetType.ENEMY) return false
    if (HitKind.ofSkill(skill).form != HitForm.MAGIC) return false
    val effects = statusEffects ?: return false

    return MagicRodCatch.catches(world, targetId, manaCost, effects)
  }

  /** A tougher body pays less stamina for the same skill. */
  private fun reducedStamina(world: World, casterId: EntityId, cost: SkillLevelCost): Int {
    return cost.staminaCostFor(world.get(casterId, CombatStats::class)?.values?.staminaCostReduction ?: 0)
  }

  /** Anything but a weapon strike or a shot, heals and buffs included: those are what Slag Shell keeps out. */
  private fun isSpell(skill: Skill): Boolean = HitKind.ofSkill(skill).form != HitForm.PHYSICAL

  private fun costFor(world: World, casterId: EntityId, strategy: SkillStrategy, skill: Skill, level: Int): SkillLevelCost {
    val cost = EssenceSkillCost.of(world, casterId, skill, strategy.costOf(skill, level))

    return cost.copy(rangeTiles = strategy.reachOf(world, casterId, cost))
  }

  /** Holds the caster in place while a channelled skill keeps acting, see [channelTick]. */
  private fun startChannel(
    world: World,
    casterId: EntityId,
    skill: Skill,
    skillLevel: Int,
    targetEntityId: EntityId?,
    targetPosition: Vec3L?,
    args: List<Long>,
  ) {
    val seconds = skill.mechanics.channelSeconds
    if (seconds <= 0f) return

    world.add(
      casterId,
      Channel(skill.id, skillLevel, targetEntityId, targetPosition, skill.mechanics.channelInterval, seconds, args)
    )
    statusEffects?.applyEffect(world, casterId, StatusEffectId.CHANNELING, skillLevel, durationSeconds = seconds.toDouble())
  }

  /** One beat of a channelled skill. A target that is gone ends the channel, as it would end a cast. */
  fun channelTick(world: World, casterId: EntityId, channel: Channel) {
    val skill = skillOf(channel.skillId) ?: return
    val strategy = skillStrategyFactory.getSkillStrategy(skill)
    val ctx = skillContextFactory.create(
      world, casterId, skill, channel.skillLevel, channel.targetEntityId, channel.targetPosition,
      costFor(world, casterId, strategy, skill, channel.skillLevel), channel.args
    ) ?: return

    try {
      strategy.onChannelTick(ctx, channel.ticks)
    } catch (e: SkillBudgetExceededException) {
      LOG.error(e) { "Channel of skill ${skill.id} by $casterId overran its execution budget" }
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
