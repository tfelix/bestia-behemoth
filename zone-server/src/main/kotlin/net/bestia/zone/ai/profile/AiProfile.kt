package net.bestia.zone.ai.profile

import net.bestia.zone.ai.domain.bestia.ActivityCycle
import net.bestia.zone.ai.domain.bestia.AttackDefinition
import net.bestia.zone.ai.domain.bestia.DefaultAttackDefinition
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.ai.ecs.AiDetail
import net.bestia.zone.bestia.DefaultAttack

/**
 * Immutable, validated runtime representation of an AI archetype, parsed from a `resources/ai/<name>.yml`
 * file. Many mobs can share one profile; it holds only static behaviour configuration, never any per-entity
 * runtime state (that lives on the `AiAgent` component and its blackboard).
 */
data class AiProfile(
  val identifier: String,
  /** See [AiProfileDto.domain]. */
  val domain: String,
  val faction: String?,
  val perception: Perception,
  val tuning: Tuning,
  val goals: List<GoalTuning>,
  val actionIds: List<String>,
  val attacks: List<AttackDefinition>,
  /** See [AiProfileDto.minDetail]. */
  val minDetail: AiDetail = AiDetail.BACKGROUND,
) {

  /**
   * This profile for one species: its attack skills plus the species' default attack at the species' [aspd],
   * which the profile never lists because it belongs to the species, not to the behaviour.
   */
  fun armedWith(defaultAttack: DefaultAttack, aspd: Int): AiProfile =
    copy(attacks = attacks + DefaultAttackDefinition.of(defaultAttack, aspd))

  /**
   * This profile as an owned bestia runs it under [orders]: the archetype's goals narrowed to the job, plus the
   * job's work and the self-care every owned bestia has. The narrowing never widens: a job cannot teach a creature
   * to hunt if its species never could.
   *
   * The fallback job adds only what the main job lacks, and those goals wait until the main job runs out of work.
   */
  fun underOrders(orders: AiConfig): AiProfile {
    val ownedBestiaGoals = AiConfig.SELF_CARE_GOALS + AiConfig.HELP_ALLY_GOAL + AiConfig.COMMISSION_GOALS
    val main = goalsOf(orders.job) + ownedBestiaGoals.map { GoalTuning(it, basePriority = null) }
    val fallback = orders.fallbackJob?.let(::goalsOf).orEmpty()
      .filter { candidate -> main.none { it.name == candidate.name } }
      .map { it.copy(onlyWhenMainJobIdle = true) }
    val fallbackActions = orders.fallbackJob?.workActions.orEmpty()

    return copy(
      goals = main + fallback,
      actionIds = (actionIds + orders.job.workActions + fallbackActions + AiConfig.SELF_CARE_ACTIONS + AiConfig.COMMISSION_ACTIONS).distinct(),
    )
  }

  private fun goalsOf(job: BestiaJob): List<GoalTuning> {
    return goals.filter { it.name in job.goalNames } + job.workGoals.map { GoalTuning(it, basePriority = null) }
  }

  /** This profile plus the attack skills a species fights with, which no shared profile can list. */
  fun withSkillAttacks(skillAttacks: List<SkillAttack>): AiProfile {
    return copy(attacks = attacks + skillAttacks)
  }

  data class Perception(
    val sightRadius: Int,
    /** See [AiProfileDto.PerceptionDto.aggroMemorySeconds]. Exposed in millis, which is what the ledger uses. */
    val aggroMemoryMs: Long,
  )

  /**
   * The numeric knobs, written into an agent's memory as permanent facts when the profile is attached, so
   * goal availability and priority read them exactly like any other state.
   */
  data class Tuning(
    val activityCycle: ActivityCycle,
    val wanderRadius: Long,
    val hungerThreshold: Int,
    val tirednessThreshold: Int,
    val restlessThreshold: Int,
    val aggression: Int,
  )

  /**
   * Which goal this archetype pursues, optionally overriding the base priority the goal declares in Kotlin.
   * A null [basePriority] means "use the goal's own".
   */
  data class GoalTuning(
    val name: String,
    val basePriority: Float?,
    /** A fallback job's goal: pursued only while the main job has nothing to do. */
    val onlyWhenMainJobIdle: Boolean = false,
  )

  companion object {
    fun fromDto(dto: AiProfileDto): AiProfile = AiProfile(
      identifier = dto.identifier,
      domain = dto.domain,
      faction = dto.faction,
      perception = Perception(
        sightRadius = dto.perception.sightRadius,
        aggroMemoryMs = (dto.perception.aggroMemorySeconds * 1_000).toLong(),
      ),
      tuning = Tuning(
        activityCycle = dto.activityCycle,
        wanderRadius = dto.wanderRadius,
        hungerThreshold = dto.hungerThreshold,
        tirednessThreshold = dto.tirednessThreshold,
        restlessThreshold = dto.restlessThreshold,
        aggression = dto.aggression,
      ),
      goals = dto.goals.map { GoalTuning(it.name, it.basePriority) },
      actionIds = dto.actions,
      attacks = dto.attacks.map { SkillAttack(id = it.id, range = it.range, baseCost = it.baseCost, skillId = it.skillId) },
      minDetail = dto.minDetail,
    )
  }
}
