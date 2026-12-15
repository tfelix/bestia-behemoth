package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.battle.ecs.status.StaminaConfig
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.core.action.ActionResolver
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.Drive
import net.bestia.zone.ai.core.state.RestingWindow
import net.bestia.zone.ai.domain.AiDomainRuntime
import net.bestia.zone.ai.domain.bestia.action.BuildSiteActionTemplate
import net.bestia.zone.travel.JourneyService
import net.bestia.zone.ai.domain.bestia.action.ClaimStationActionTemplate
import net.bestia.zone.ai.domain.bestia.action.CollectPropActionTemplate
import net.bestia.zone.ai.domain.bestia.action.FellTreeActionTemplate
import net.bestia.zone.ai.domain.bestia.action.GatherWork
import net.bestia.zone.ai.domain.bestia.action.TakeFoodFromChestActionTemplate
import net.bestia.zone.ai.domain.bestia.action.ChestExchange
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.AiProfile
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.CombatTargetPromotion
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.casting.SkillExecutionService
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.care.BagCare
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.navigation.NavigationService
import org.springframework.stereotype.Service
import kotlin.random.Random

/**
 * Builds live creatures out of [BestiaDomain].
 *
 * This is where the collaborators the wild archetypes need are held, and the reason `AiAgentFactory` no
 * longer holds them: a factory that constructed one domain's templates itself would have to grow every
 * other domain's dependencies as well.
 */
@Service
class BestiaRuntime(
  navigation: NavigationService,
  private val skills: SkillExecutionService,
  private val attackExecution: AttackExecutionService,
  private val basicAttacks: BasicAttackResolver,
  private val care: BagCare,
  private val promotion: CombatTargetPromotion,
  private val aoi: EntityAOIService,
  private val handover: ItemHandover,
  private val stations: StationClaims,
  /** Where wandering draws from. Defaulted for the server; a test passes a seed to pin a walk. */
  random: Random = Random.Default,
  private val news: BestiaNews = BestiaNews { },
  private val items: ItemTemplateRegistry? = null,
  private val stamina: StaminaConfig = StaminaConfig(),
  private val labour: LabourLedger = LabourLedger(),
  private val repairs: StructureRepairs = StructureRepairs.NONE,
  private val journeys: JourneyService? = null,
  private val guildDrops: GuildStorageDrops = GuildStorageDrops.NONE,
  private val tending: DeviceTending = DeviceTending.NONE,
  private val handovers: CommissionHandover = CommissionHandover.NONE,
  private val mail: MailCourier = MailCourier.NONE,
) : AiDomainRuntime {

  /** One shared instance: it holds only stateless collaborators, so there is nothing per-agent about it. */
  private val locomotion = Locomotion(navigation, random)

  override val catalogue = BestiaDomain

  override val reads: ComponentClassSet =
    GatherWork.READS + FellTreeActionTemplate.READS + ChestExchange.READS + TakeFoodFromChestActionTemplate.READS +
      ClaimStationActionTemplate.READS + BuildSiteActionTemplate.READS + repairs.reads + guildDrops.reads +
      tending.reads + handovers.reads + mail.reads

  override val writes: ComponentClassSet =
    CollectPropActionTemplate.WRITES + FellTreeActionTemplate.WRITES + ClaimStationActionTemplate.WRITES +
      BuildSiteActionTemplate.WRITES + repairs.writes + guildDrops.writes + tending.writes + mail.writes

  override val drives: List<Drive> = BestiaDomain.DRIVES

  /**
   * Tuning facts never decay, hence [Blackboard.PERMANENT]: an attack range that quietly expired after ten
   * minutes would silently fall back to the domain default and change how the creature fights.
   */
  override fun attach(memory: Blackboard, profile: AiProfile, homePosition: Vec3L, config: AiConfig?) {
    val tuning = profile.tuning
    memory.set(BestiaDomain.HOME_POSITION, homePosition, Blackboard.PERMANENT)
    memory.set(BestiaDomain.ACTIVITY_CYCLE, tuning.activityCycle, Blackboard.PERMANENT)
    memory.set(BestiaDomain.WANDER_RADIUS, tuning.wanderRadius, Blackboard.PERMANENT)
    memory.set(BestiaDomain.ATTACK_RANGE, attackRangeOf(profile), Blackboard.PERMANENT)
    memory.set(BestiaDomain.HUNGER_THRESHOLD, tuning.hungerThreshold, Blackboard.PERMANENT)
    memory.set(BestiaDomain.TIREDNESS_THRESHOLD, tuning.tirednessThreshold, Blackboard.PERMANENT)
    memory.set(BestiaDomain.RESTLESS_THRESHOLD, tuning.restlessThreshold, Blackboard.PERMANENT)

    // The player's courage step overrides the archetype's aggression. Everything else about the species is not
    // theirs to change.
    memory.set(BestiaDomain.AGGRESSION, config?.courage?.aggression ?: tuning.aggression, Blackboard.PERMANENT)

    if (config != null) attachOrders(memory, config, homePosition, tuning.wanderRadius)
  }

  /** The lines an owned bestia looks after itself and gets out of a fight at, and where it works. */
  private fun attachOrders(memory: Blackboard, config: AiConfig, homePosition: Vec3L, speciesRadius: Long) {
    val overrides = config.overrides.clamped()
    val retreatLine = overrides.retreatBelowHealthPct ?: config.courage.retreatBelowHealthPct
    val areaRadius = overrides.areaRadius?.toLong() ?: speciesRadius

    memory.set(BestiaDomain.MAIN_JOB, config.job, Blackboard.PERMANENT)
    config.fallbackJob?.let { memory.set(BestiaDomain.FALLBACK_JOB, it, Blackboard.PERMANENT) }
    memory.set(BestiaDomain.RULES, config.rules, Blackboard.PERMANENT)
    memory.set(BestiaDomain.CARE_ITEMS, config.careItems, Blackboard.PERMANENT)
    memory.set(BestiaDomain.GATHER_FILTER, config.gatherFilter, Blackboard.PERMANENT)
    if (config.route.isSet) memory.set(BestiaDomain.ROUTE, config.route, Blackboard.PERMANENT)
    config.areaPlaceId?.let { memory.set(BestiaDomain.AREA_PLACE_ID, it, Blackboard.PERMANENT) }
    config.chestPlaceId?.let { memory.set(BestiaDomain.CHEST_PLACE_ID, it, Blackboard.PERMANENT) }
    memory.set(BestiaDomain.WANDER_RADIUS, areaRadius, Blackboard.PERMANENT)
    memory.set(
      BestiaDomain.EAT_BELOW_STAMINA_PCT,
      overrides.eatBelowStaminaPct ?: BestiaDomain.DEFAULT_EAT_BELOW_STAMINA_PCT,
      Blackboard.PERMANENT,
    )
    memory.set(
      BestiaDomain.HEAL_BELOW_HEALTH_PCT,
      overrides.healBelowHealthPct ?: BestiaDomain.DEFAULT_HEAL_BELOW_HEALTH_PCT,
      Blackboard.PERMANENT,
    )
    memory.set(
      BestiaDomain.HAUL_AT_LOAD_PCT,
      overrides.haulAtLoadPct ?: BestiaDomain.DEFAULT_HAUL_AT_LOAD_PCT,
      Blackboard.PERMANENT,
    )
    retreatLine?.let { memory.set(BestiaDomain.RETREAT_BELOW_HEALTH_PCT, it, Blackboard.PERMANENT) }
    memory.set(BestiaDomain.FLEES_ON_SIGHT, config.courage.fleesOnSight, Blackboard.PERMANENT)
    memory.set(BestiaDomain.TAKES_ON_STRONGER_FOES, config.courage.takesOnStrongerFoes, Blackboard.PERMANENT)
    memory.set(BestiaDomain.HELPS_ALLIES, !config.staysOutOfFights, Blackboard.PERMANENT)
    memory.set(BestiaDomain.SHELTERS_FROM_STORMS, config.courage.sheltersFromStorms, Blackboard.PERMANENT)

    val area = WorkArea(homePosition, areaRadius)
    listOfNotNull(config.job, config.fallbackJob).forEach { job ->
      areaKeyOf(job)?.let { memory.set(it, area, Blackboard.PERMANENT) }
    }
  }

  private fun areaKeyOf(job: BestiaJob) = when (job) {
    BestiaJob.GATHER -> BestiaDomain.GATHER_AREA
    BestiaJob.CRAFT -> BestiaDomain.CRAFT_AREA
    BestiaJob.MINE -> BestiaDomain.MINE_AREA
    BestiaJob.GUARD -> BestiaDomain.GUARD_AREA
    BestiaJob.BUILD -> BestiaDomain.BUILD_AREA
    BestiaJob.TEND -> BestiaDomain.TEND_AREA
    BestiaJob.COURIER -> BestiaDomain.COURIER_AREA
    BestiaJob.REST, BestiaJob.TRANSPORT, BestiaJob.FOLLOW -> null
  }

  override val mainJobIdle = Precondition(BestiaDomain::mainJobIdle)

  // A ranged species stops at shooting distance; one that also bites lets the target come to it.
  private fun attackRangeOf(profile: AiProfile): Long =
    profile.attacks.filterIsInstance<DefaultAttackDefinition>().maxOfOrNull { it.range }
      ?: BestiaDomain.DEFAULT_ATTACK_RANGE

  override fun resolver(profile: AiProfile): ActionResolver {
    return BestiaDomain.resolver(
      profile.actionIds,
      BestiaDomain.Collaborators(
        locomotion, skills, attackExecution, basicAttacks, care, promotion, aoi, handover, stations, profile.attacks,
        news, { itemId -> items?.identifierOf(itemId) }, labour, stamina.fellLabourSeconds, repairs, journeys,
        stamina.carryLabourSecondsPerTile, guildDrops, tending, handovers, mail,
      )
    )
  }

  /** A species sleeps by its own cycle, so there is nothing individual to read out of [memory] here. */
  override fun restingWindow(profile: AiProfile, memory: Blackboard): RestingWindow {
    return BestiaDomain.restingWindow(profile.tuning.activityCycle)
  }
}
