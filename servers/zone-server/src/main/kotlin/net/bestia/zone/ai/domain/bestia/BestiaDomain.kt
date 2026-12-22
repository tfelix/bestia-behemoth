package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.ai.profile.GatherFilter
import net.bestia.zone.ai.profile.OrderRule
import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.ai.bt.Locomotion
import net.bestia.zone.ai.core.action.ActionResolver
import net.bestia.zone.ai.core.action.ActionTemplate
import net.bestia.zone.ai.core.action.CompositeActionResolver
import net.bestia.zone.ai.core.goal.Combine
import net.bestia.zone.ai.core.goal.Curve
import net.bestia.zone.ai.core.goal.Goal
import net.bestia.zone.ai.core.goal.linear
import net.bestia.zone.ai.core.goal.priority
import net.bestia.zone.ai.core.precondition.Precondition
import net.bestia.zone.ai.core.precondition.Preconditions
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.core.state.Drive
import net.bestia.zone.ai.core.state.RestingWindow
import net.bestia.zone.ai.core.state.MemoryScope
import net.bestia.zone.ai.core.state.StateKey
import net.bestia.zone.ai.core.state.WorldState
import net.bestia.zone.ai.domain.AiDomainCatalogue
import net.bestia.zone.ai.domain.bestia.action.ApproachTargetActionTemplate
import net.bestia.zone.ai.domain.bestia.action.AttackActionTemplate
import net.bestia.zone.ai.domain.bestia.action.ClaimStationActionTemplate
import net.bestia.zone.ai.domain.bestia.action.CollectPropActionTemplate
import net.bestia.zone.ai.domain.bestia.action.EatVegetationActionTemplate
import net.bestia.zone.ai.domain.bestia.action.FellTreeActionTemplate
import net.bestia.zone.ai.domain.bestia.action.HaulToChestActionTemplate
import net.bestia.zone.ai.domain.bestia.action.RunMailActionTemplate
import net.bestia.zone.ai.domain.bestia.action.TendDeviceActionTemplate
import net.bestia.zone.ai.domain.bestia.action.RetreatHomeActionTemplate
import net.bestia.zone.ai.domain.bestia.action.ShelterActionTemplate
import net.bestia.zone.ai.domain.bestia.action.BuildSiteActionTemplate
import net.bestia.zone.ai.domain.bestia.action.RepairStructureActionTemplate
import net.bestia.zone.ai.domain.bestia.action.DeliverActionTemplate
import net.bestia.zone.ai.domain.bestia.action.DeliverToGuildActionTemplate
import net.bestia.zone.ai.domain.bestia.action.LoadUpActionTemplate
import net.bestia.zone.ai.domain.bestia.action.StockFromActionTemplate
import net.bestia.zone.ai.profile.TransportRoute
import net.bestia.zone.travel.JourneyService
import net.bestia.zone.ai.domain.bestia.action.UseFromBagActionTemplate
import net.bestia.zone.ai.domain.bestia.action.FollowMasterActionTemplate
import net.bestia.zone.ai.domain.bestia.action.HandOverCommissionActionTemplate
import net.bestia.zone.ai.domain.bestia.action.ReturnHomeActionTemplate
import net.bestia.zone.ai.domain.bestia.action.ReturnToMiddleActionTemplate
import net.bestia.zone.ai.domain.bestia.action.SleepActionTemplate
import net.bestia.zone.ai.domain.bestia.action.TakeFoodFromChestActionTemplate
import net.bestia.zone.ai.domain.bestia.action.WalkToVegetationActionTemplate
import net.bestia.zone.ai.domain.bestia.action.WanderActionTemplate
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.CombatTargetPromotion
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.care.BagCare
import net.bestia.zone.item.care.CareItems
import net.bestia.zone.item.container.ItemHandover

/**
 * The concrete GOAP domain for bestia mobs: state keys, the goal catalogue, and the catalogue of
 * [ActionTemplate]s that ground them. Built on top of the domain-agnostic `ai/core` the same way
 * `net.bestia.zone.ai.core.MarketDomain` demonstrates it for the villager scenario, but composed from
 * small, independently testable templates rather than one big resolver closure.
 *
 * ### Who writes what
 *
 * Keys divide into three groups, and keeping them straight is what stops the AI from believing things
 * that never happened:
 *
 *  - **Observations** ([POSITION], [HEALTH_PCT], [ENEMY_IN_SIGHT], [TARGET_POSITION], [IS_NIGHT], ...) are
 *    written only by the perception system, from the real world. No action's effect may claim them.
 *  - **Profile knobs** ([WANDER_RADIUS], [HUNGER_THRESHOLD], [AGGRESSION], [ACTIVITY_CYCLE], ...) are written
 *    once, permanently, when a profile is attached, and read by goal availability and priority.
 *  - **Beliefs** ([KNOWN_VEGETATION], [TARGET_DEAD], [RESTED], and the drives
 *    [HUNGER]/[TIREDNESS]/[RESTLESSNESS]) are what an action's effects may update, and only once that
 *    action's behaviour tree has actually reported success. Perception may *clear* a belief its observations
 *    contradict — that is how [RESTED] and [TARGET_DEAD] end — but it never asserts one.
 *
 * The planner still simulates effects over observation keys during A* — `walkTo(spot)` has to be able
 * to imagine standing on the spot, or no plan involving movement could ever be found. The rule is about
 * what gets *written back* to live memory afterwards, not about what the search may hypothesise.
 */
object BestiaDomain : AiDomainCatalogue {

  /** What a profile's `domain:` names to get this one. See [net.bestia.zone.ai.domain.AiDomains]. */
  const val ID = "bestia"

  override val id = ID

  /** Grid tiles counted as "arrived" — [net.bestia.zone.geometry.Vec3L.distance] is exact tile distance. */
  const val ARRIVAL_RADIUS = 1L
  /**
   * Tiles a creature may stray from its home before [Goals.RETURN_HOME] pulls it back.
   *
   * A home range, not a tether. At the five tiles this was, a creature scattered once by its den stood
   * within a few paces of that spot for the rest of its life, so a pack stayed the knot it was seeded as and
   * no amount of density made the country look inhabited. It has to be at least comparable to the spacing
   * between creatures, or neighbouring ranges never overlap and the field reads as pinned scenery.
   *
   * Stride is a separate question - see [net.bestia.zone.ai.bt.Locomotion.WANDER_STEP_TILES].
   */
  const val DEFAULT_WANDER_RADIUS = 24L
  const val DEFAULT_ATTACK_RANGE = 1L
  const val DEFAULT_RESTLESS_THRESHOLD = 60

  /**
   * Tiredness at or below which a creature counts as rested.
   *
   * Shared between [Goals.SLEEP]'s desired state and the sleep behaviour's own "am I done" test on purpose:
   * two copies of this number would let a creature stop sleeping while its goal still considered it tired,
   * or the reverse, and both read as a mob twitching in and out of bed.
   */
  const val RESTED_TIREDNESS = 20

  /** Care lines an owned bestia looks after itself at, until its orders can change them. */
  const val DEFAULT_EAT_BELOW_STAMINA_PCT = 40
  const val DEFAULT_HEAL_BELOW_HEALTH_PCT = 50

  /** A retreat ends this close to home: near enough to be out of the fight, far enough not to be a single tile. */
  const val RETREAT_ARRIVAL_RADIUS = 3L

  /** Close enough to its shelter spot to wait out the storm there. */
  const val SHELTER_ARRIVAL_RADIUS = 1L

  /** How far a follower lets its master get ahead before it catches up, in tiles. */
  const val FOLLOW_LEASH = 6L

  // ------------------------------------------------------------ shared with every domain

  // Re-exported rather than redeclared. Keys are equal by name, so these already addressed the same slots
  // as `CommonKeys`; aliasing makes that visible and leaves one declaration to get the metadata right.
  val POSITION = CommonKeys.POSITION
  val HEALTH_PCT = CommonKeys.HEALTH_PCT
  val ENEMY_IN_SIGHT = CommonKeys.ENEMY_IN_SIGHT
  val TARGET_ID = CommonKeys.TARGET_ID
  val TARGET_POSITION = CommonKeys.TARGET_POSITION
  val IS_AGGRO = CommonKeys.IS_AGGRO
  val IS_NIGHT = CommonKeys.IS_NIGHT
  val HOME_POSITION = CommonKeys.HOME_POSITION
  val WANDER_RADIUS = CommonKeys.WANDER_RADIUS
  val HUNGER_THRESHOLD = CommonKeys.HUNGER_THRESHOLD
  val TIREDNESS_THRESHOLD = CommonKeys.TIREDNESS_THRESHOLD
  val RESTLESS_THRESHOLD = CommonKeys.RESTLESS_THRESHOLD
  val HUNGER = CommonKeys.HUNGER
  val TIREDNESS = CommonKeys.TIREDNESS
  val RESTLESSNESS = CommonKeys.RESTLESSNESS
  val RESTED = CommonKeys.RESTED
  val TARGET_DEAD = CommonKeys.TARGET_DEAD
  val TARGET_LEVEL_LEAD = CommonKeys.TARGET_LEVEL_LEAD

  // ------------------------------------------------------------------ this domain

  /** How close it gets before it attacks: the reach of its longest default attack. */
  val ATTACK_RANGE = StateKey<Long>("attackRange", retain = Blackboard.PERMANENT)

  /** The reach of a shot its held weapon can fire now; absent without a ranged weapon or ammo for it. */
  val SHOT_REACH = StateKey<Long>("shotReach", observed = true)

  /** 0..100 temperament knob; scales how strongly the kill goals are wanted. */
  val AGGRESSION = StateKey<Int>("aggression", retain = Blackboard.PERMANENT)

  /** Stamina left, 0..100. Only an owned bestia acts on it. */
  val STAMINA_PCT = StateKey<Int>("staminaPct", observed = true, retain = Blackboard.PERMANENT)

  /** Whether its own bag holds something it may eat for stamina, or put on for health. See [BagCare]. */
  val FOOD_IN_BAG = StateKey<Boolean>("foodInBag", observed = true)
  val HEAL_IN_BAG = StateKey<Boolean>("healInBag", observed = true)

  /** The items an owned bestia's orders allow or forbid it on top of common food and bandages. */
  val CARE_ITEMS = StateKey<CareItems>("careItems", retain = Blackboard.PERMANENT)

  /** An owned bestia's care and courage lines, from its orders. Wild mobs have none. */
  val EAT_BELOW_STAMINA_PCT = StateKey<Int>("eatBelowStaminaPct", retain = Blackboard.PERMANENT)
  val HEAL_BELOW_HEALTH_PCT = StateKey<Int>("healBelowHealthPct", retain = Blackboard.PERMANENT)
  val RETREAT_BELOW_HEALTH_PCT = StateKey<Int>("retreatBelowHealthPct", retain = Blackboard.PERMANENT)
  val FLEES_ON_SIGHT = StateKey<Boolean>("fleesOnSight", retain = Blackboard.PERMANENT)
  val TAKES_ON_STRONGER_FOES = StateKey<Boolean>("takesOnStrongerFoes", retain = Blackboard.PERMANENT)

  /** Whether it joins the fights of its master and its master's other bestias. Wild mobs have no allies. */
  val HELPS_ALLIES = StateKey<Boolean>("helpsAllies", retain = Blackboard.PERMANENT)

  /** It gave up a fight and walks home, noticing nobody. See `LeashSystem`. */
  val BREAKING_OFF = StateKey<Boolean>("breakingOff", retain = Blackboard.PERMANENT)

  /** It hunts the wild now, whenever no player is there to fight. */
  val HUNTS_PREY = StateKey<Boolean>("huntsPrey", retain = Blackboard.PERMANENT)

  /** Its target is hurting its master or another of its master's bestias. See `PerceptionSystem`. */
  val ALLY_ATTACKED = StateKey<Boolean>("allyAttacked", observed = true)

  /** Whether its courage sends it under a roof in a storm. Wild mobs have none and weather it out. */
  val SHELTERS_FROM_STORMS = StateKey<Boolean>("sheltersFromStorms", retain = Blackboard.PERMANENT)

  /** A storm rages where it stands. See `StormSense`. */
  val STORM_HERE = StateKey<Boolean>("stormHere", observed = true)

  /** A roof or a good Base Camp keeps the storm off where it stands. */
  val UNDER_ROOF = StateKey<Boolean>("underRoof", observed = true)

  /** Where it waits out a storm: a roof of its master's, a town's door, or home. */
  val SHELTER_SPOT = StateKey<Vec3L>("shelterSpot", observed = true)

  /**
   * A planning device and never written, like the townsfolk's `SHELTERED`: [Goals.SHELTER] needs a desired state,
   * and the storm passing is not one a bestia can reach.
   */
  val WAITED_OUT_STORM = StateKey<Boolean>("waitedOutStorm")

  /** A foe this many levels above a bestia is stronger, and its courage decides whether to start that fight. */
  const val STRONGER_FOE_LEVEL_LEAD = 5

  /** How full its bag is, 0..100 of what it can carry. */
  val BAG_LOAD_PCT = StateKey<Int>("bagLoadPct", observed = true)

  /** A gatherer stops gathering at this load, so it never has to leave a find on the ground for want of room. */
  const val DEFAULT_HAUL_AT_LOAD_PCT = 80

  /** The load it carries its bag to the chest at, when its orders set one. */
  val HAUL_AT_LOAD_PCT = StateKey<Int>("haulAtLoadPct", retain = Blackboard.PERMANENT)

  /** The named area its orders give it to work in. See `PlaceSense`. */
  val AREA_PLACE_ID = StateKey<Long>("areaPlaceId", retain = Blackboard.PERMANENT)

  /** The named chest its orders give it, instead of the nearest. See `JobChestSense`. */
  val CHEST_PLACE_ID = StateKey<Long>("chestPlaceId", retain = Blackboard.PERMANENT)

  /** The job areas a work area place moves: every job's own, under whichever key it uses. */
  val WORK_AREAS: List<StateKey<WorkArea>>
    get() = listOf(GATHER_AREA, CRAFT_AREA, MINE_AREA, GUARD_AREA, BUILD_AREA, TEND_AREA, COURIER_AREA)

  /** What the senses found in [WORK_AREAS] and near them; worth nothing once those move. See [HomeGround]. */
  val SEEN_IN_WORK_AREAS: List<StateKey<*>>
    get() = listOf(
      GATHERABLES, OPEN_STATIONS, OPEN_SHAFTS, OPEN_SITES, OPEN_REPAIRS, OPEN_DEVICES, MAIL_RUNS,
      JOB_CHEST, NO_CHEST_NEAR, CHEST_HAS_ROOM, GOODS_TO_HAUL, FOOD_IN_CHEST, FOOD_STOCK_IN_CHEST,
    )

  /** An owned bestia's rules, read from the top. See [ruleSays]. */
  val RULES = StateKey<List<OrderRule>>("orderRules", retain = Blackboard.PERMANENT)

  /** The job an owned bestia's orders give it first. Its fallback job waits until [mainJobIdle]. */
  val MAIN_JOB = StateKey<BestiaJob>("mainJob", retain = Blackboard.PERMANENT)

  /** The job its orders give it for when [MAIN_JOB] has nothing to do. */
  val FALLBACK_JOB = StateKey<BestiaJob>("fallbackJob", retain = Blackboard.PERMANENT)

  /** What an owned gatherer's orders let it take. See `GatherSense`. */
  val GATHER_FILTER = StateKey<GatherFilter>("gatherFilter", retain = Blackboard.PERMANENT)

  /** The props a gatherer last saw in its area, nearest first. See `GatherSense`. */
  val GATHERABLES = StateKey<List<Gatherable>>("gatherables")

  /** Props a gatherer failed to take, by prop id. It looks past them for a while. */
  val GIVEN_UP = StateKey<Set<Long>>("givenUpProps", retain = 300f)

  /** Gathered something a moment ago: [Goals.GATHER] is met by one prop, and wanted again once this lapses. */
  val GATHERED = StateKey<Boolean>("gathered", retain = 1f)

  /** The chest a gatherer fills; absent when its master has none near the area. See `JobChestSense`. */
  val JOB_CHEST = StateKey<JobChest>("jobChest", observed = true)

  /** Whether its master has no chest near its area, so its own bag is all it can fill. Absent until it looked. */
  val NO_CHEST_NEAR = StateKey<Boolean>("noChestNear", observed = true)

  /** Whether the job chest has a free slot, or takes some of what the bag holds. */
  val CHEST_HAS_ROOM = StateKey<Boolean>("chestHasRoom", observed = true)

  /** Whether the job chest holds food the bestia may eat. */
  val FOOD_IN_CHEST = StateKey<Boolean>("foodInChest", observed = true)

  /** The stamina all the food it may eat would give, in its bag and in its job chest. See `BagCare.staminaStockOf`. */
  val FOOD_STOCK_IN_BAG = StateKey<Int>("foodStockInBag", observed = true)
  val FOOD_STOCK_IN_CHEST = StateKey<Int>("foodStockInChest", observed = true)

  /** Its station waits because the next product does not fit in its bag. Set by the station while it waits. */
  val NO_ROOM_FOR_PRODUCT = StateKey<Boolean>("noRoomForProduct", observed = true, retain = 10f)

  /** Why it stopped working, as its master was told; absent while it can work. See `JobChestSense`. */
  val STOPPED_FOR = StateKey<WorkStop>("stoppedFor", retain = Blackboard.PERMANENT)

  /** Whether the bag holds goods for the job chest that still fit in it. */
  val GOODS_TO_HAUL = StateKey<Boolean>("goodsToHaul", observed = true)

  /** Where a bestia under GATHER orders works; absent under any other job. */
  val GATHER_AREA = StateKey<WorkArea>("gatherArea", retain = Blackboard.PERMANENT)

  /** Where a bestia under CRAFT orders looks for stations to work; absent under any other job. */
  val CRAFT_AREA = StateKey<WorkArea>("craftArea", retain = Blackboard.PERMANENT)

  /** Where a bestia under MINE orders looks for shafts to work; absent under any other job. */
  val MINE_AREA = StateKey<WorkArea>("mineArea", retain = Blackboard.PERMANENT)

  /** Where a bestia under BUILD orders works on its master's construction sites; absent under any other job. */
  val BUILD_AREA = StateKey<WorkArea>("buildArea", retain = Blackboard.PERMANENT)

  /** Where a bestia under TEND orders looks after its master's devices; absent under any other job. */
  val TEND_AREA = StateKey<WorkArea>("tendArea", retain = Blackboard.PERMANENT)

  /** Where a bestia under COURIER orders takes mail sacks: the post office in it. Absent under any other job. */
  val COURIER_AREA = StateKey<WorkArea>("courierArea", retain = Blackboard.PERMANENT)

  /** Its mail work, none or one: sacks to hand in at their office, or an office to take sacks at. See `MailSense`. */
  val MAIL_RUNS = StateKey<List<MailRun>>("mailRuns", observed = true)

  /**
   * Was at an office a moment ago: [Goals.RUN_MAIL] is met, and wanted again once this lapses. Long enough that a
   * route board with nothing for it does not keep it running back and forth.
   */
  val MAIL_RAN = StateKey<Boolean>("mailRan", retain = 60f)

  /** The board of the town it stands in, where it has a commission's work to hand over. See `CommissionSense`. */
  val HANDOVER_BOARD = StateKey<HandoverBoard>("handoverBoard", observed = true)

  /** Clicked that board a moment ago: [Goals.HAND_OVER_COMMISSION] is met, and wanted again once this lapses. */
  val HANDED_OVER = StateKey<Boolean>("handedOver", retain = 5f)

  /** Its master's devices in its tend area that want it, nearest first. See `TendSense`. */
  val OPEN_DEVICES = StateKey<List<OpenDevice>>("openDevices", observed = true)

  /** Saw a device through a moment ago: [Goals.TEND] is met by one device, and wanted again once this lapses. */
  val TENDED = StateKey<Boolean>("tended", retain = 1f)

  /** Its master's construction sites in its build area, nearest first. See `BuildSense`. */
  val OPEN_SITES = StateKey<List<OpenSite>>("openSites")

  /** Its master's damaged buildings in its build area, nearest first, once no site is left. See `BuildSense`. */
  val OPEN_REPAIRS = StateKey<List<OpenRepair>>("openRepairs")

  /** Buildings a builder could not repair, by structure id: it had no materials for them. It looks past them a while. */
  val GIVEN_UP_REPAIRS = StateKey<Set<Long>>("givenUpRepairs", retain = 600f)

  /** The structure whose site it works on, so the diary hears once that site stands. See `BuildSense`. */
  val BUILDS_STRUCTURE = StateKey<Long>("buildsStructure", retain = Blackboard.PERMANENT)

  /** Saw a site through a moment ago: [Goals.BUILD] is met by one site, and wanted again once this lapses. */
  val BUILT = StateKey<Boolean>("built", retain = 1f)

  /** A carrier's route, from its orders. See `CarrierRouteSense`. */
  val ROUTE = StateKey<TransportRoute>("route", retain = Blackboard.PERMANENT)

  /** The two chests of its route; absent while either is gone. */
  val FROM_CHEST = StateKey<JobChest>("fromChest", observed = true)
  val TO_CHEST = StateKey<JobChest>("toChest", observed = true)

  /** Where a route that ends in the guild storage hands its goods in, instead of [TO_CHEST]. */
  val TO_STEWARD = StateKey<GuildStorageDrops.Steward>("toSteward", observed = true)

  /** Whether its bag holds cargo for the end of the route. */
  val CARGO_IN_BAG = StateKey<Boolean>("cargoInBag", observed = true)

  /** Whether the end of the route takes some of what it carries, or has a free slot. */
  val TO_HAS_ROOM = StateKey<Boolean>("toHasRoom", observed = true)

  /** Whether enough cargo waits at the start to set off, as the route's "leave when" says. */
  val LOAD_WAITING = StateKey<Boolean>("loadWaiting", observed = true)

  /** Whether its bag holds what it keeps at the start while the start is short of it, and how many short. */
  val KEEP_IN_BAG = StateKey<Boolean>("keepInBag", observed = true)
  val KEEP_SHORT = StateKey<Int>("keepShort", observed = true)

  /** Why the master was last told its carrier stopped, so a stop is told once. */
  val ROUTE_PAUSE_TOLD = StateKey<String>("routePauseTold", retain = Blackboard.PERMANENT)

  /** Where the one its master plays stands, while its master plays. Followers only. See `FollowSense`. */
  val MASTER_POSITION = StateKey<Vec3L>("masterPosition", observed = true)

  /** Whether its master plays now; absent until a follower first looked. Kept to notice its master leave. */
  val MASTER_AT_PLAY = StateKey<Boolean>("masterAtPlay", retain = Blackboard.PERMANENT)

  /** Where a bestia under GUARD orders holds off intruders; absent under any other job. */
  val GUARD_AREA = StateKey<WorkArea>("guardArea", retain = Blackboard.PERMANENT)

  /** A guard has walked back to the middle of its area since its last fight. Perception clears it on every target. */
  val BACK_IN_MIDDLE = StateKey<Boolean>("backInMiddle", retain = Blackboard.PERMANENT)

  /** Its master's stations in its craft area that wait for a free crafter, nearest first. See `StationSense`. */
  val OPEN_STATIONS = StateKey<List<OpenStation>>("openStations")

  /** Whether it works a station now. */
  val AT_WORK = StateKey<Boolean>("atWork")

  /** Whether the station it works is a mining shaft. */
  val AT_SHAFT = StateKey<Boolean>("atShaft")

  /** Its master's shafts in its mine area that wait for a miner, nearest first. See `StationSense`. */
  val OPEN_SHAFTS = StateKey<List<OpenStation>>("openShafts")

  /** When this species sleeps, against the world's day/night cycle. See [isRestingPhase]. */
  val ACTIVITY_CYCLE = StateKey<ActivityCycle>("activityCycle", retain = Blackboard.PERMANENT)


  /** The nearest grazeable spots this creature itself walked over; see `ForageSense`. */
  val KNOWN_VEGETATION = StateKey<List<VegetationMemory>>("knownVegetation", retain = Blackboard.PERMANENT)

  /**
   * What a creature's body does to it while nothing else is happening.
   *
   * Peckish in about three real minutes and sleepy in seven, against the world clock. Tiredness runs
   * backwards while asleep, and twenty times as fast, so a full night is slept off well before dawn; an
   * interrupted night therefore means something, because the recovery is continuous rather than a jump when
   * the sleeping finishes.
   *
   * Restlessness is against the wall instead, because it decides how long a creature stands about between
   * roams and that is something a player watches: at 15 a second it crosses [DEFAULT_RESTLESS_THRESHOLD]
   * four seconds after a roam spent it, which is the pause `Wander` already leaves between the legs of one.
   */
  val DRIVES = listOf(
    Drive.perGameHour(HUNGER, 660f),
    Drive.perGameHour(TIREDNESS, 300f, whileSleeping = -6_000f),
    Drive.perRealSecond(RESTLESSNESS, 15f),
  )

  /** A species sleeps by the sun, so its window is whatever its [ActivityCycle] calls resting. */
  fun restingWindow(cycle: ActivityCycle): RestingWindow {
    return RestingWindow { _, isNight -> cycle.isRestingAt(isNight) }
  }

  // ------------------------------------------------------------------- helpers

  internal fun distanceOrMax(a: Vec3L?, b: Vec3L?): Long =
    if (a == null || b == null) Long.MAX_VALUE else a.distance(b)

  /**
   * Whether it is this creature's bedtime: the world's [IS_NIGHT] read through its own [ACTIVITY_CYCLE].
   *
   * Two overloads because the two readers genuinely differ. Goals ask against the frozen [WorldState] the
   * plan was made from; the sleep behaviour asks against the agent's *live* memory, because "is it still
   * night" is a question about now rather than about the moment the decision was taken — a creature that
   * consulted the snapshot would sleep until dawn according to a sky it saw hours ago.
   */
  fun isRestingPhase(state: WorldState): Boolean =
    isRestingPhase(state.get(ACTIVITY_CYCLE), state.get(IS_NIGHT))

  fun isRestingPhase(memory: Blackboard): Boolean =
    isRestingPhase(memory.get(ACTIVITY_CYCLE), memory.get(IS_NIGHT))

  /**
   * Unknown reads as "not resting", never as resting: an agent perception has not looked at yet has no idea
   * what time it is, and a creature must not lie down on the strength of an observation nobody has made —
   * the same rule [homeDistanceOrNull] exists for.
   */
  private fun isRestingPhase(cycle: ActivityCycle?, night: Boolean?): Boolean =
    night != null && (cycle ?: ActivityCycle.CATHEMERAL).isRestingAt(night)

  /**
   * Distance from home, or null when either position is unknown.
   *
   * Null rather than a sentinel on purpose. It used to fall back to [Long.MAX_VALUE], which made a
   * *brand-new* agent — one perception has not looked at yet, so with no position in memory — appear to be
   * infinitely far from home, so the very first thing every creature wanted to do was go home. A goal must
   * not be available on the strength of an observation nobody has made.
   */
  private fun homeDistanceOrNull(state: WorldState): Long? {
    val position = state.get(POSITION) ?: return null
    val home = state.get(HOME_POSITION) ?: return null
    return position.distance(home)
  }

  private fun wanderRadiusOf(state: WorldState): Long = state.get(WANDER_RADIUS) ?: DEFAULT_WANDER_RADIUS

  private fun healthPctOf(state: WorldState): Int = state.get(HEALTH_PCT) ?: 100

  private fun enemyInSight(state: WorldState): Boolean = state.get(ENEMY_IN_SIGHT) == true

  private fun eatLineOf(state: WorldState): Int = state.get(EAT_BELOW_STAMINA_PCT) ?: DEFAULT_EAT_BELOW_STAMINA_PCT

  private fun bagLoadOf(state: WorldState): Int = state.get(BAG_LOAD_PCT) ?: 0

  private fun healLineOf(state: WorldState): Int = state.get(HEAL_BELOW_HEALTH_PCT) ?: DEFAULT_HEAL_BELOW_HEALTH_PCT

  /** Below its eat line, or told by a rule to eat. */
  private fun needsFood(state: WorldState): Boolean =
    (state.get(STAMINA_PCT) ?: 100) < eatLineOf(state) || ruleSays(state, OrderRule.Action.EAT)

  /** Below its heal line, or told by a rule to heal. */
  private fun needsHealing(state: WorldState): Boolean =
    healthPctOf(state) < healLineOf(state) || ruleSays(state, OrderRule.Action.HEAL)

  /** Full enough to carry its bag to the chest, or told by a rule to do so now. */
  fun bagFull(state: WorldState): Boolean =
    bagLoadOf(state) >= haulLineOf(state) || ruleSays(state, OrderRule.Action.HAUL_NOW) ||
      state.get(NO_ROOM_FOR_PRODUCT) == true

  private fun haulLineOf(state: WorldState): Int = state.get(HAUL_AT_LOAD_PCT) ?: DEFAULT_HAUL_AT_LOAD_PCT

  /**
   * Whether the main job has run out of work, so the fallback job may run: nothing left to gather and the bag
   * hauled, or no station or shaft waiting and none being worked. Not before its sense has looked once: a bestia
   * that just got its orders would otherwise start on its fallback job first.
   */
  fun mainJobIdle(state: WorldState): Boolean {
    return when (state.get(MAIN_JOB)) {
      BestiaJob.GATHER -> state.get(GATHERABLES)?.isEmpty() == true && state.get(GOODS_TO_HAUL) != true
      BestiaJob.CRAFT -> !atCraftStation(state) && state.get(OPEN_STATIONS)?.isEmpty() == true
      BestiaJob.MINE -> !atShaft(state) && state.get(OPEN_SHAFTS)?.isEmpty() == true
      BestiaJob.BUILD -> state.get(OPEN_SITES)?.isEmpty() == true && state.get(OPEN_REPAIRS).isNullOrEmpty()
      BestiaJob.TEND -> state.get(OPEN_DEVICES)?.isEmpty() == true && state.get(GOODS_TO_HAUL) != true
      BestiaJob.COURIER -> state.get(MAIL_RUNS)?.isEmpty() == true || (state.get(MAIL_RAN) == true && !carriesMail(state))
      BestiaJob.TRANSPORT -> state.get(LOAD_WAITING) == false && state.get(CARGO_IN_BAG) != true
      BestiaJob.FOLLOW -> state.get(MASTER_AT_PLAY) == false
      else -> false
    }
  }

  /** A courier whose next run hands sacks in. */
  private fun carriesMail(state: WorldState): Boolean = state.get(MAIL_RUNS)?.any { it.delivers } == true

  fun atShaft(state: WorldState): Boolean = state.get(AT_WORK) == true && state.get(AT_SHAFT) == true

  fun atCraftStation(state: WorldState): Boolean = state.get(AT_WORK) == true && state.get(AT_SHAFT) != true

  /**
   * Whether courage says to get out: hurt below its retreat line, or a timid one seeing an enemy at all.
   * Shared by [Goals.RETREAT] and its action, so the walk home is never planned for any other reason.
   */
  fun retreatWarranted(state: WorldState): Boolean {
    if (ruleSays(state, OrderRule.Action.HOLD_GROUND)) return false

    val line = state.get(RETREAT_BELOW_HEALTH_PCT)
    val hurt = line != null && healthPctOf(state) < line
    val frightened = state.get(FLEES_ON_SIGHT) == true && enemyInSight(state)
    return hurt || frightened || ruleSays(state, OrderRule.Action.RETREAT)
  }

  /** In a storm, and its courage or a rule says to hide from it, while no rule says to work on. */
  fun seeksShelter(state: WorldState): Boolean {
    if (state.get(STORM_HERE) != true) return false
    val courageSays = state.get(SHELTERS_FROM_STORMS) == true && !ruleSays(state, OrderRule.Action.KEEP_WORKING)

    return courageSays || ruleSays(state, OrderRule.Action.SHELTER)
  }

  /** A follower whose master plays: it stays by them instead of keeping to home. */
  fun followsMaster(state: WorldState): Boolean {
    return state.get(MASTER_POSITION) != null
  }

  private fun strayedFromMaster(state: WorldState): Boolean {
    return followsMaster(state) && distanceOrMax(state.get(POSITION), state.get(MASTER_POSITION)) > FOLLOW_LEASH
  }

  /** Under a roof already, or at the spot it set off for. */
  fun atShelter(state: WorldState): Boolean {
    return state.get(UNDER_ROOF) == true ||
      distanceOrMax(state.get(POSITION), state.get(SHELTER_SPOT)) <= SHELTER_ARRIVAL_RADIUS
  }

  /** A crafter or miner whose station stands under a roof works on through a storm. */
  fun worksUnderRoof(state: WorldState): Boolean {
    return state.get(AT_WORK) == true && state.get(UNDER_ROOF) == true
  }

  /** Whether its way home is warranted: out of a fight, told by a rule to rest there, or out of food. */
  fun headsHome(state: WorldState): Boolean =
    retreatWarranted(state) || restsAtHome(state)

  /** Whether the first of its rules that holds says to [action]. Wild mobs have no rules. */
  fun ruleSays(state: WorldState, action: OrderRule.Action): Boolean {
    return state.get(RULES)?.firstOrNull { holds(it, state) }?.action == action
  }

  private fun holds(rule: OrderRule, state: WorldState): Boolean {
    val threshold = rule.threshold ?: 0

    return when (rule.condition) {
      OrderRule.Condition.STAMINA_BELOW -> (state.get(STAMINA_PCT) ?: 100) < threshold
      OrderRule.Condition.HEALTH_BELOW -> healthPctOf(state) < threshold
      OrderRule.Condition.BAG_ABOVE -> bagLoadOf(state) > threshold
      OrderRule.Condition.NIGHT -> state.get(IS_NIGHT) == true
      OrderRule.Condition.DAY -> state.get(IS_NIGHT) == false
      OrderRule.Condition.STRONGER_FOE_IN_SIGHT ->
        enemyInSight(state) && (state.get(TARGET_LEVEL_LEAD) ?: 0) >= STRONGER_FOE_LEVEL_LEAD
      OrderRule.Condition.STORM -> state.get(STORM_HERE) == true
    }
  }

  /** Told by a rule to rest at home, or out of food: no work, no roaming, until that no longer holds. */
  private fun restsAtHome(state: WorldState): Boolean {
    return ruleSays(state, OrderRule.Action.REST_AT_HOME) || outOfFood(state)
  }

  /** Resting at home or hiding from a storm: work and roaming wait. */
  private fun holdsWork(state: WorldState): Boolean {
    return restsAtHome(state) || seeksShelter(state)
  }

  /**
   * Below its eat line with nothing it may eat in its bag or its chest. It waits at home, where rest alone never
   * lifts it back over the line, until somebody brings food. Wild mobs have no eat line to fall below.
   */
  fun outOfFood(state: WorldState): Boolean {
    return outOfFood(state.get(EAT_BELOW_STAMINA_PCT), state.get(STAMINA_PCT), state.get(FOOD_IN_BAG), state.get(FOOD_IN_CHEST))
  }

  /** The same, against live memory, for a watcher that is not planning. */
  fun outOfFood(memory: Blackboard): Boolean {
    return outOfFood(memory.get(EAT_BELOW_STAMINA_PCT), memory.get(STAMINA_PCT), memory.get(FOOD_IN_BAG), memory.get(FOOD_IN_CHEST))
  }

  private fun outOfFood(eatLine: Int?, staminaPct: Int?, foodInBag: Boolean?, foodInChest: Boolean?): Boolean {
    val hungry = eatLine != null && (staminaPct ?: 100) < eatLine

    return hungry && foodInBag != true && foodInChest != true
  }

  /** Wild mobs have no courage and take on anything. */
  private fun courageHoldsBack(state: WorldState): Boolean {
    val stronger = (state.get(TARGET_LEVEL_LEAD) ?: 0) >= STRONGER_FOE_LEVEL_LEAD

    return stronger && state.get(TAKES_ON_STRONGER_FOES) == false
  }

  fun atRetreat(state: WorldState): Boolean =
    (homeDistanceOrNull(state) ?: Long.MAX_VALUE) <= RETREAT_ARRIVAL_RADIUS

  /**
   * How badly sleeping is wanted purely because of the hour, independent of how tired the creature is.
   *
   * The value is chosen against the other goals' bases rather than picked for feel: at 0.9 of [Goals.SLEEP]'s
   * base it outranks a starving creature's [Goals.EAT_VEGETATION] (80 at its maximum) but stays under
   * [Goals.KILL_ATTACKER] (95) — so a diurnal animal sleeps the night through rather than grazing in the
   * dark, and still wakes up the moment something bites it.
   */
  private val restingPhaseUrgency = Curve { state -> if (isRestingPhase(state)) 0.9 else 0.0 }

  /** Of 100: one that breaks off a fight goes home before it sleeps or grazes, any other when nothing presses. */
  private val homeUrgency = Curve { state -> if (state.get(BREAKING_OFF) == true) 0.96 else 0.7 }

  object Goals {

    val EAT_VEGETATION = Goal(
      name = "EatVegetation",
      priority = priority(base = 80f) { consider(HUNGER.linear()) },
      availability = Precondition { s -> (s.get(HUNGER) ?: 0) >= (s.get(HUNGER_THRESHOLD) ?: 85) && !seeksShelter(s) },
      desiredState = listOf(Preconditions.atMost(HUNGER, 15)),
    )

    /**
     * Sleeping, for either of the two reasons a creature does it: because it is worn out, or because it is
     * that creature's night.
     *
     * [Combine.MAX] rather than the default mean, and that is what keeps the second reason from diluting the
     * first. Averaged, a wide-awake animal at bedtime would score `(0 + 0.9) / 2`, and an exhausted one at
     * noon `(0.95 + 0) / 2` — both halved by the consideration that does not apply. Taking the maximum reads
     * as "whichever reason is pressing", and for an [ActivityCycle.CATHEMERAL] archetype (every profile that
     * existed before activity cycles did) [restingPhaseUrgency] is flat zero, so the maximum is the tiredness
     * term and nothing about those profiles changes.
     *
     * The desired state needs both conditions for the same reason: a tiredness ceiling alone is already met
     * by a rested creature, so at nightfall the goal would count as satisfied and be skipped. See [RESTED].
     */
    val SLEEP = Goal(
      name = "Sleep",
      priority = priority(base = 90f, combine = Combine.MAX) {
        consider(TIREDNESS.linear())
        consider(restingPhaseUrgency)
      },
      availability = Precondition { s ->
        val tired = (s.get(TIREDNESS) ?: 0) >= (s.get(TIREDNESS_THRESHOLD) ?: 80) || isRestingPhase(s)
        // A follower stays awake while its master plays, or it would be left behind asleep.
        tired && !ruleSays(s, OrderRule.Action.KEEP_WORKING) && (!seeksShelter(s) || atShelter(s)) && !followsMaster(s)
      },
      desiredState = listOf(
        Preconditions.atMost(TIREDNESS, RESTED_TIREDNESS),
        Preconditions.equalTo(RESTED, true),
      ),
    )

    /**
     * Fires once the bestia has wandered further than its [WANDER_RADIUS] from [HOME_POSITION].
     * Unlike the drive-based goals this isn't gated on a decaying resource but on a live distance check
     * over two positional keys at once, which is why its availability is a raw [Precondition] lambda
     * rather than one of the single-key [Preconditions] helpers.
     */
    val RETURN_HOME = Goal(
      name = "ReturnHome",
      priority = priority(base = 100f) { consider(homeUrgency) },
      // Unknown distance means unavailable, never "infinitely far" — see homeDistanceOrNull.
      availability = Precondition { s ->
        (homeDistanceOrNull(s) ?: 0L) > wanderRadiusOf(s) && !seeksShelter(s) && !followsMaster(s)
      },
      desiredState = listOf(Precondition { s -> (homeDistanceOrNull(s) ?: Long.MAX_VALUE) <= wanderRadiusOf(s) }),
    )

    /**
     * Retaliation: gated purely on [IS_AGGRO], which perception flips true when this bestia is hit.
     * Available to any archetype, however peaceful — being attacked is not something a profile opts
     * into.
     *
     * A wild mob never runs away, so for it this is the *whole* of what being attacked provokes, and its base
     * outranks every goal a wild mob has on purpose: a creature that is being hit fights back rather than
     * wandering off to graze or lying down to sleep mid-fight. Only an owned bestia's [RETREAT] outranks it. It stays available however badly hurt — there is no
     * health floor below which a cornered animal stops defending itself.
     */
    val KILL_ATTACKER = Goal(
      name = "KillAttacker",
      priority = priority(base = 95f),
      availability = Preconditions.equalTo(IS_AGGRO, true),
      desiredState = listOf(Preconditions.equalTo(TARGET_DEAD, true)),
      replanOn = setOf(TARGET_ID),
    )

    /**
     * Unprovoked aggression: attack whatever hostile is in sight. Only archetypes that list it are
     * aggressive on sight, which is what separates a wolf from a deer.
     *
     * Availability is the bare sighting, with no health floor under it. It used to also require *not* being
     * wounded, which paired off against a flee goal enabled by the same threshold — exactly one of the two
     * was ever available, so a hurt predator broke off and ran instead of charging. With fleeing gone that
     * gate had nothing to hand over to: it would have left a wounded hunter with its target in plain sight
     * and no goal about it at all, standing still until something else became available.
     *
     * [HEALTH_PCT] survives as a *consideration* rather than a gate, which is the part of the old behaviour
     * worth keeping: a badly hurt aggressor still wants the kill less than a healthy one, so it will drop a
     * fight it merely picked in favour of eating or sleeping. Being attacked is a different question and
     * [KILL_ATTACKER] answers it, unscaled. That is also why an owned bestia's courage may hold it back from a
     * stronger foe here and still lets it fight back.
     */
    val KILL_ENEMY = Goal(
      name = "KillEnemy",
      priority = priority(base = 85f) {
        consider(AGGRESSION.linear())
        consider(HEALTH_PCT.linear())
      },
      availability = Precondition { s -> enemyInSight(s) && !courageHoldsBack(s) && !holdsWork(s) },
      desiredState = listOf(Preconditions.equalTo(TARGET_DEAD, true)),
      replanOn = setOf(TARGET_ID),
    )

    /**
     * An owned bestia joining a fight its master or another of its master's bestias is in. Between [KILL_ENEMY] and
     * [KILL_ATTACKER]: an ally under attack matters more than a foe that only stands there, and its own attacker
     * more than an ally's. Courage holds it back as from [KILL_ENEMY], and a timid one never joins.
     */
    val HELP_ALLY = Goal(
      name = AiConfig.HELP_ALLY_GOAL,
      priority = priority(base = 90f),
      availability = Precondition { s ->
        s.get(ALLY_ATTACKED) == true && s.get(FLEES_ON_SIGHT) != true && !courageHoldsBack(s) && !holdsWork(s)
      },
      desiredState = listOf(Preconditions.equalTo(TARGET_DEAD, true)),
      replanOn = setOf(TARGET_ID),
    )

    /**
     * Idle ambling, an ordinary goal thanks to [RESTLESSNESS]. Lowest base priority, so anything with a
     * real drive behind it wins.
     */
    val WANDER = Goal(
      name = "Wander",
      priority = priority(base = 20f) { consider(RESTLESSNESS.linear()) },
      availability = Precondition { s ->
        (s.get(RESTLESSNESS) ?: 0) >= (s.get(RESTLESS_THRESHOLD) ?: DEFAULT_RESTLESS_THRESHOLD) && !holdsWork(s) &&
          !followsMaster(s)
      },
      desiredState = listOf(Preconditions.atMost(RESTLESSNESS, 20)),
    )

    /**
     * An owned bestia putting on a bandage or eating something healing from its own bag. Above
     * [KILL_ATTACKER] so it does so mid-fight, which is when it matters.
     */
    val HEAL_FROM_BAG = Goal(
      name = "HealFromBag",
      priority = priority(base = 96f),
      availability = Precondition { s -> needsHealing(s) && s.get(HEAL_IN_BAG) == true },
      desiredState = listOf(Precondition { s -> !needsHealing(s) }),
    )

    /** An owned bestia eating from its own bag once its stamina runs low. Not mid-fight: food can wait. */
    val EAT_FROM_BAG = Goal(
      name = "EatFromBag",
      priority = priority(base = 88f),
      availability = Precondition { s -> needsFood(s) && s.get(FOOD_IN_BAG) == true },
      desiredState = listOf(Precondition { s -> !needsFood(s) }),
    )

    /** Out of food with stamina low: fetch some from the job chest. Just under [EAT_FROM_BAG], which then eats it. */
    val RESTOCK_FOOD = Goal(
      name = "RestockFood",
      priority = priority(base = 87f),
      availability = Precondition { s ->
        needsFood(s) && s.get(FOOD_IN_BAG) != true && s.get(FOOD_IN_CHEST) == true
      },
      desiredState = listOf(Preconditions.equalTo(FOOD_IN_BAG, true)),
    )

    /**
     * An owned bestia walking home out of a fight its courage says it is losing. Above every other goal,
     * [KILL_ATTACKER] included, or it would never leave a fight. Satisfied once home: if the attacker follows
     * it there, [KILL_ATTACKER] takes over again, and while it stays hurt it does not stray far.
     */
    val RETREAT = Goal(
      name = "Retreat",
      priority = priority(base = 97f),
      availability = Precondition { s -> retreatWarranted(s) && !atRetreat(s) },
      desiredState = listOf(Precondition { s -> atRetreat(s) }),
    )

    /**
     * A gatherer at work, one prop per plan. Under [RETURN_HOME], whose radius is the area's own, so it never
     * works its way out of the area; over [WANDER], so idling is what it does once nothing is left.
     */
    val GATHER = Goal(
      name = "Gather",
      priority = priority(base = 60f),
      // With a full chest a gatherer stops, rather than gather what it could never put away. With none, it fills its bag.
      availability = Precondition { s ->
        val hasRoom = s.get(CHEST_HAS_ROOM) == true || s.get(NO_CHEST_NEAR) == true
        !s.get(GATHERABLES).isNullOrEmpty() && !bagFull(s) && hasRoom && !holdsWork(s)
      },
      desiredState = listOf(Preconditions.equalTo(GATHERED, true)),
    )

    /**
     * A gatherer or crafter carrying its goods to its chest, once its bag is nearly full, the area is picked clean or
     * its station has no room for the next product. Over [RETURN_HOME], so a chest outside the area is reached rather
     * than turned back from.
     */
    val HAUL_TO_CHEST = Goal(
      name = "HaulToChest",
      priority = priority(base = 75f),
      availability = Precondition { s ->
        val pickedClean = s.get(GATHER_AREA) != null && s.get(GATHERABLES).isNullOrEmpty()
        // A tender carries the crystals in once every device in its area is seen to; they weigh little.
        val allTended = s.get(TEND_AREA) != null && s.get(OPEN_DEVICES).isNullOrEmpty()
        s.get(GOODS_TO_HAUL) == true && (bagFull(s) || pickedClean || allTended) && !holdsWork(s)
      },
      desiredState = listOf(Preconditions.equalTo(GOODS_TO_HAUL, false)),
    )

    /**
     * A free crafter taking a station that waits for one. The station is then its home, so [RETURN_HOME] keeps it
     * there; over [WANDER], so idling is what it does once no station waits.
     */
    val CRAFT = Goal(
      name = "Craft",
      priority = priority(base = 60f),
      availability = Precondition { s ->
        s.get(AT_WORK) != true && !s.get(OPEN_STATIONS).isNullOrEmpty() && !holdsWork(s)
      },
      desiredState = listOf(Precondition(::atCraftStation)),
    )

    /**
     * A miner taking a shaft that has no miner, as [CRAFT] takes a station. Its own list and desired state, so a
     * bestia that crafts and mines never takes a shaft for its crafting or a station for its mining.
     */
    val MINE = Goal(
      name = "Mine",
      priority = priority(base = 60f),
      availability = Precondition { s ->
        s.get(AT_WORK) != true && !s.get(OPEN_SHAFTS).isNullOrEmpty() && !holdsWork(s)
      },
      desiredState = listOf(Precondition(::atShaft)),
    )

    /**
     * A tender seeing to its master's devices, one per plan: emptying what they made into its bag and loading them,
     * fetching from the chest on the way. Over [WANDER], so idling is what it does once every device is seen to.
     */
    val TEND = Goal(
      name = "Tend",
      priority = priority(base = 60f),
      availability = Precondition { s -> !s.get(OPEN_DEVICES).isNullOrEmpty() && !holdsWork(s) },
      desiredState = listOf(Preconditions.equalTo(TENDED, true)),
    )

    /**
     * A courier running the mail: to its sacks' office to hand them in, or to the office in its area to take sacks.
     * Over [WANDER], so idling is what it does while the route board has nothing for it.
     */
    val RUN_MAIL = Goal(
      name = "RunMail",
      priority = priority(base = 60f),
      availability = Precondition { s -> !s.get(MAIL_RUNS).isNullOrEmpty() && !holdsWork(s) },
      desiredState = listOf(Preconditions.equalTo(MAIL_RAN, true)),
    )

    /**
     * Hands over the commission work it carries for the town it stands in, such as a Transport crate, whatever its
     * job: the job can wait, a deadline cannot. Under eating and fleeing, so it does not starve on the way.
     */
    val HAND_OVER_COMMISSION = Goal(
      name = "HandOverCommission",
      priority = priority(base = 79f),
      availability = Precondition { s -> s.get(HANDOVER_BOARD) != null },
      desiredState = listOf(Preconditions.equalTo(HANDED_OVER, true)),
    )

    /**
     * A builder working on its master's construction sites, one site per plan, until it stands, and then repairing
     * its master's buildings. Over [WANDER], so idling is what it does once nothing is left.
     */
    val BUILD = Goal(
      name = "Build",
      priority = priority(base = 60f),
      availability = Precondition { s ->
        (!s.get(OPEN_SITES).isNullOrEmpty() || !s.get(OPEN_REPAIRS).isNullOrEmpty()) && !holdsWork(s)
      },
      desiredState = listOf(Preconditions.equalTo(BUILT, true)),
    )

    /**
     * A carrier taking its load to the end of its route. Over [RETURN_HOME], whose home for a carrier is the start of
     * the route, so it does not turn back halfway; under care, fighting and shelter.
     */
    val DELIVER = Goal(
      name = "Deliver",
      priority = priority(base = 75f),
      availability = Precondition { s ->
        s.get(CARGO_IN_BAG) == true && s.get(TO_HAS_ROOM) == true && s.get(FROM_CHEST) != null && !holdsWork(s)
      },
      desiredState = listOf(Preconditions.equalTo(CARGO_IN_BAG, false)),
    )

    /** A carrier bringing what it keeps at the start of its route there, when no load gives it a reason to go. */
    val STOCK_FROM = Goal(
      name = "StockFrom",
      priority = priority(base = 74f),
      availability = Precondition { s -> s.get(KEEP_IN_BAG) == true && s.get(FROM_CHEST) != null && !holdsWork(s) },
      desiredState = listOf(Preconditions.equalTo(KEEP_IN_BAG, false)),
    )

    /** A carrier fetching a load from the start of its route, once enough waits there and the end has room. */
    val LOAD_UP = Goal(
      name = "LoadUp",
      priority = priority(base = 73f),
      availability = Precondition { s ->
        s.get(CARGO_IN_BAG) != true && s.get(LOAD_WAITING) == true && s.get(TO_HAS_ROOM) == true && !holdsWork(s)
      },
      desiredState = listOf(Preconditions.equalTo(CARGO_IN_BAG, true)),
    )

    /** A guard walking back to the middle of its area once a fight is over. Over [WANDER], under the kill goals. */
    val RETURN_TO_MIDDLE = Goal(
      name = "ReturnToMiddle",
      priority = priority(base = 70f),
      availability = Precondition { s -> s.get(GUARD_AREA) != null && !enemyInSight(s) && !holdsWork(s) },
      desiredState = listOf(Preconditions.equalTo(BACK_IN_MIDDLE, true)),
    )

    /**
     * An owned bestia told by a rule to rest at home, at night for example. Over the work goals, which wait while the
     * rule holds, and under care and fighting back.
     */
    val REST_AT_HOME = Goal(
      name = "RestAtHome",
      priority = priority(base = 80f),
      availability = Precondition { s -> restsAtHome(s) && !atRetreat(s) },
      desiredState = listOf(Precondition { s -> atRetreat(s) }),
    )

    /**
     * An owned bestia waiting out a storm under a roof, as its courage or a rule says. Over the work goals, which wait
     * meanwhile, and under care and fighting. A crafter or miner under a roof works on instead.
     */
    val SHELTER = Goal(
      name = "Shelter",
      priority = priority(base = 84f),
      availability = Precondition { s ->
        seeksShelter(s) && !worksUnderRoof(s) && (atShelter(s) || s.get(SHELTER_SPOT) != null)
      },
      desiredState = listOf(Preconditions.equalTo(WAITED_OUT_STORM, true)),
    )

    /**
     * A follower catching up with its master. Over [RETURN_HOME] and the work of a fallback job, which wait while
     * its master plays; under fighting, shelter and resting at home.
     */
    val STAY_NEAR_MASTER = Goal(
      name = "StayNearMaster",
      priority = priority(base = 78f),
      availability = Precondition { s -> strayedFromMaster(s) && !holdsWork(s) },
      desiredState = listOf(Precondition { s -> !strayedFromMaster(s) }),
    )

    val ALL = listOf(
      EAT_VEGETATION, SLEEP, RETURN_HOME, KILL_ATTACKER, KILL_ENEMY, WANDER, HEAL_FROM_BAG, EAT_FROM_BAG, RETREAT,
      GATHER, HAUL_TO_CHEST, RESTOCK_FOOD, CRAFT, MINE, RETURN_TO_MIDDLE, REST_AT_HOME, HELP_ALLY, SHELTER, BUILD,
      DELIVER, STOCK_FROM, LOAD_UP, STAY_NEAR_MASTER, TEND, HAND_OVER_COMMISSION, RUN_MAIL,
    )

    val BY_NAME = ALL.associateBy { it.name }
  }

  /**
   * What a template needs beyond the planning contract, bundled so adding a collaborator does not widen
   * eight lambdas. Two services rather than one because a bestia can both bite and cast, and those are
   * different pathways: see [AttackExecutionService] and [AiSkillCaster].
   */
  data class Collaborators(
    val locomotion: Locomotion,
    val skills: AiSkillCaster,
    val attackExecution: AttackExecutionService,
    val basicAttacks: BasicAttackResolver,
    val care: BagCare,
    val promotion: CombatTargetPromotion,
    val aoi: EntityAOIService,
    val handover: ItemHandover,
    val stations: StationClaims,
    val attacks: List<AttackDefinition> = emptyList(),
    /** Tells the master's diary what an owned bestia did. */
    val news: BestiaNews = BestiaNews { },
    /** An item's identifier, which the diary names it by. */
    val identifierOf: (Long) -> String? = { null },
    /** Where work is booked for stamina, and what felling one tree is worth there; see `StaminaConfig`. */
    val labour: LabourLedger = LabourLedger(),
    val fellLabourSeconds: Float = 0f,
    val repairs: StructureRepairs = StructureRepairs.NONE,
    /** How a carrier crosses a long route; null walks all of it. */
    val journeys: JourneyService? = null,
    val carryLabourSecondsPerTile: Float = 0f,
    val guildDrops: GuildStorageDrops = GuildStorageDrops.NONE,
    /** How a tender empties and loads its master's devices. */
    val tending: DeviceTending = DeviceTending.NONE,
    /** How a bestia finishes a commission it took on for its master. */
    val handovers: CommissionHandover = CommissionHandover.NONE,
    /** How a courier takes and hands in mail sacks. */
    val mail: MailCourier = MailCourier.NONE,
  )

  /**
   * How to build each template this domain knows, keyed by the id a profile names it with.
   *
   * Templates need real collaborators now that they carry behaviour as well as a planning contract, so this
   * is a map of *factories* rather than of instances. Keeping it as one map means [actionIds] and
   * [actionTemplates] cannot drift apart, which a hand-maintained second list of ids inevitably would.
   */
  private val TEMPLATE_FACTORIES: Map<String, (Collaborators) -> ActionTemplate> = mapOf(
    "wander" to { c -> WanderActionTemplate(c.locomotion) },
    "returnHome" to { c -> ReturnHomeActionTemplate(c.locomotion) },
    "followMaster" to { c -> FollowMasterActionTemplate(c.locomotion, c.journeys) },
    "returnToMiddle" to { c -> ReturnToMiddleActionTemplate(c.locomotion) },
    "walkToVegetation" to { c -> WalkToVegetationActionTemplate(c.locomotion) },
    "eatVegetation" to { _ -> EatVegetationActionTemplate() },
    "sleep" to { _ -> SleepActionTemplate() },
    "approachTarget" to { c -> ApproachTargetActionTemplate(c.locomotion) },
    "attack" to { c -> AttackActionTemplate(c.attacks, c.skills, c.attackExecution, c.basicAttacks, c.locomotion) },
    "healFromBag" to { c -> UseFromBagActionTemplate.heal(c.care) },
    "eatFromBag" to { c -> UseFromBagActionTemplate.eat(c.care) },
    "retreatHome" to { c -> RetreatHomeActionTemplate(c.locomotion) },
    "shelter" to { c -> ShelterActionTemplate(c.locomotion) },
    "buildSite" to { c -> BuildSiteActionTemplate(c.locomotion) },
    "repairStructure" to { c -> RepairStructureActionTemplate(c.locomotion, c.repairs, c.handover, c.aoi) },
    "loadUp" to { c -> LoadUpActionTemplate(c.locomotion, c.journeys, c.care, c.handover, c.aoi) },
    "stockFrom" to { c -> StockFromActionTemplate(c.locomotion, c.journeys, c.handover, c.aoi) },
    "deliverToGuild" to { c ->
      DeliverToGuildActionTemplate(
        c.locomotion, c.journeys, c.guildDrops,
        DeliverActionTemplate.Work(c.care, c.handover, c.aoi, c.news, c.identifierOf, c.labour, c.carryLabourSecondsPerTile),
      )
    },
    "deliver" to { c ->
      DeliverActionTemplate(
        c.locomotion, c.journeys,
        DeliverActionTemplate.Work(c.care, c.handover, c.aoi, c.news, c.identifierOf, c.labour, c.carryLabourSecondsPerTile),
      )
    },
    "collectProp" to { c -> CollectPropActionTemplate(c.locomotion) },
    "fellTree" to { c ->
      FellTreeActionTemplate(c.locomotion, c.attackExecution, c.promotion, c.aoi, c.attacks, c.labour, c.fellLabourSeconds)
    },
    "haulToChest" to { c -> HaulToChestActionTemplate(c.locomotion, c.care, c.handover, c.aoi, c.news, c.identifierOf) },
    "takeFoodFromChest" to { c -> TakeFoodFromChestActionTemplate(c.locomotion, c.care, c.handover, c.aoi) },
    "claimStation" to { c -> ClaimStationActionTemplate.forStations(c.locomotion, c.stations) },
    "claimShaft" to { c -> ClaimStationActionTemplate.forShafts(c.locomotion, c.stations) },
    "tendDevice" to { c -> TendDeviceActionTemplate(c.locomotion, c.tending, c.handover, c.aoi) },
    "runMail" to { c -> RunMailActionTemplate(c.locomotion, c.journeys, c.mail) },
    "handOverCommission" to { c -> HandOverCommissionActionTemplate(c.locomotion, c.handovers) },
  )

  /** Every action id a profile may name, for fail-fast validation at boot without building anything. */
  override val actionIds: Set<String> get() = TEMPLATE_FACTORIES.keys

  override val goalsByName: Map<String, Goal> get() = Goals.BY_NAME

  /** Every action template this domain knows, keyed by [ActionTemplate.id] for profile lookups. */
  fun actionTemplates(collaborators: Collaborators): Map<String, ActionTemplate> =
    TEMPLATE_FACTORIES.mapValues { (_, build) -> build(collaborators) }

  /** Builds the [ActionResolver] for a profile's declared [actionIds]. */
  fun resolver(actionIds: List<String>, collaborators: Collaborators): ActionResolver {
    val catalog = actionTemplates(collaborators)
    return CompositeActionResolver(actionIds.mapNotNull { catalog[it] })
  }
}
