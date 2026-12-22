package net.bestia.zone.ai.bt.leaves

import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.BtNode
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.battle.attack.AttackOutcome
import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.battle.attack.BattleAttack
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.util.EntityId

/**
 * Uses a catalogued skill on [targetId] through [skills]. For a plain bite or swing use [BasicAttack]
 * instead — a basic attack is not a catalogue row and needs neither `KnownSkills` nor a script.
 *
 * SUCCESS once the skill has landed, FAILURE when it cannot be used now, so the tree can fall back on something
 * else. RUNNING while the cast bar of an area attack runs: the creature stands still, and the AI leaves it alone
 * until the bar is gone, see `AiActSystem`.
 */
class UseSkill(
  private val targetId: EntityId,
  private val skillId: Long,
  private val skills: AiSkillCaster,
  private val locomotion: Locomotion,
) : BtNode {

  override fun tick(context: BtContext): Status {
    val world = context.world
    if (!world.isAlive(targetId)) return Status.FAILURE

    return when (skills.cast(world, context.entityId, skillId, targetId)) {
      AiSkillCaster.Result.REFUSED -> Status.FAILURE
      AiSkillCaster.Result.LANDED -> Status.SUCCESS
      AiSkillCaster.Result.CASTING -> {
        locomotion.stopAfterStep(world, context.entityId)
        Status.RUNNING
      }
    }
  }

  override fun toString(): String = "UseSkill(skill=$skillId, target=$targetId)"
}

/**
 * Swings or shoots at [targetId] with the attack an entity has when it has nothing else: no catalogue row,
 * no script, no mana, no cast bar. For a bestia that is its species' default attack.
 *
 * Separate from [UseSkill] because the two share nothing but the word "attack". This is also what mobs use,
 * which is why nothing seeds them a skill id any more — the old arrangement had them casting id 0, a row that
 * is not in `skills.yml` and never was.
 *
 * Rate limiting is *not* the tree's job here, unlike [UseSkill]: the attack delay lives on the entity, so
 * wrapping this in a `cooldown { }` would add a second cadence that reset every time the agent replanned.
 *
 * Resolves inline rather than off-thread: a swing does no world manipulation beyond staging the damage.
 */
class BasicAttack(
  private val targetId: EntityId,
  private val attacks: AttackExecutionService,
  private val attack: BattleAttack,
) : BtNode {

  override fun tick(context: BtContext): Status {
    val world = context.world
    if (!world.isAlive(targetId)) return Status.FAILURE

    return when (attacks.attack(world, context.entityId, targetId, attack)) {
      AttackOutcome.SWUNG -> Status.SUCCESS
      // Neither is a reason to replan, and FAILURE would be one: AiActSystem clears the plan on it.
      AttackOutcome.NOT_READY, AttackOutcome.OUT_OF_RANGE -> Status.RUNNING
      AttackOutcome.IMPOSSIBLE, AttackOutcome.REFUSED, AttackOutcome.OUT_OF_AMMO, AttackOutcome.CANNOT_FELL -> Status.FAILURE
    }
  }

  override fun toString(): String = "BasicAttack(target=$targetId)"
}

/**
 * Shoots [targetId] with the ranged weapon the entity holds, taking the shot fresh from its quiver each time.
 *
 * An empty quiver is FAILURE, and quietly: the agent replans and `HeldWeaponSense` hands it back its own attack,
 * where a player clicking would be told.
 */
class ShootHeldWeapon(
  private val targetId: EntityId,
  private val attacks: AttackExecutionService,
  private val basicAttacks: BasicAttackResolver,
  private val baseAttackMotionMs: Int,
) : BtNode {

  override fun tick(context: BtContext): Status {
    val world = context.world
    if (!world.isAlive(targetId)) return Status.FAILURE

    val shot = basicAttacks.shotOf(world, context.entityId, baseAttackMotionMs) ?: return Status.FAILURE

    return when (attacks.attack(world, context.entityId, targetId, shot)) {
      AttackOutcome.SWUNG -> Status.SUCCESS
      AttackOutcome.NOT_READY, AttackOutcome.OUT_OF_RANGE -> Status.RUNNING
      AttackOutcome.IMPOSSIBLE, AttackOutcome.REFUSED, AttackOutcome.OUT_OF_AMMO, AttackOutcome.CANNOT_FELL -> Status.FAILURE
    }
  }

  override fun toString(): String = "ShootHeldWeapon(target=$targetId)"
}

/**
 * Stands still for [seconds] of simulated time, then succeeds — sleeping, grazing, anything whose
 * whole point is that it takes a while.
 *
 * Counting elapsed time rather than ticks keeps the duration honest across the different cadences the
 * act system can be driven at, including a test stepping the world by hand.
 */
class Wait(private val seconds: Float) : BtNode {

  init {
    require(seconds > 0f) { "Wait requires seconds > 0, got $seconds" }
  }

  private var elapsed = 0f

  override fun tick(context: BtContext): Status {
    elapsed += context.deltaTime
    if (elapsed >= seconds) return Status.SUCCESS

    context.requestWake(context.currentTick + context.ticksFor(seconds - elapsed))
    return Status.RUNNING
  }

  override fun toString(): String = "Wait(${seconds}s)"
}
