package net.bestia.zone.ai.profile

import jakarta.persistence.Column
import jakarta.persistence.Convert
import jakarta.persistence.Embeddable
import jakarta.persistence.Transient
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import net.bestia.zone.item.care.CareItems

/**
 * A bestia's orders: what it does while its owner is not driving it, and the only AI surface a player can change.
 * See `bestia-docs/content/docs/mechanics/bestias/bestia-ai.md`.
 *
 * ### Why a fixed vocabulary rather than the goal list
 *
 * The obvious design — show the player the archetype's goals with a priority slider each — leaks internal goal
 * names into the client, is impossible to balance, and gives no way to say "only while idling". Worse, priority
 * is an input to an A* search, so unconstrained values are unconstrained planner cost.
 *
 * A small enumerated vocabulary avoids all of that. Every [job] compiles to a fixed, reviewed set of goals
 * (see [BestiaJob.goalNames]), and every [courage] step to a fixed aggression. The player expresses intent; the
 * server decides what that means.
 *
 * Stored inline on `PlayerBestia`. All fields are defaulted, which is also what gives Kotlin the no-arg
 * constructor Hibernate needs for an embeddable.
 */
@Embeddable
data class AiConfig(
  @Enumerated(EnumType.STRING)
  val job: BestiaJob = BestiaJob.REST,

  @Enumerated(EnumType.STRING)
  val courage: Courage = Courage.STEADY,

  /** What it does while [job] has nothing to do. See [BestiaJob.takesFallback]. */
  @Enumerated(EnumType.STRING)
  @Column(name = "fallback_job")
  val fallbackJob: BestiaJob? = null,

  /** Stored by whoever stores these orders, as its own nullable embedded value. See `PlayerBestia.aiConfig`. */
  @Transient
  val overrides: OrderOverrides = OrderOverrides(),

  /** Read from the top; the first that holds decides. */
  @Convert(converter = OrderRulesConverter::class)
  @Column(name = "order_rules", length = 400)
  val rules: List<OrderRule> = emptyList(),

  /** The named area it works in, instead of the one around its home. */
  @Column(name = "area_place_id")
  val areaPlaceId: Long? = null,

  /** The named chest it hauls to and eats from, instead of the nearest one. */
  @Column(name = "chest_place_id")
  val chestPlaceId: Long? = null,

  @Convert(converter = CareItemsConverter::class)
  @Column(name = "care_items", length = 400)
  val careItems: CareItems = CareItems(),

  @Convert(converter = GatherFilterConverter::class)
  @Column(name = "gather_filter", length = 400)
  val gatherFilter: GatherFilter = GatherFilter(),

  /** Keeps out of fights its master and its master's other bestias are in: for one too frail to help. */
  @Column(name = "stays_out_of_fights", nullable = false, columnDefinition = "boolean default false")
  val staysOutOfFights: Boolean = false,

  /** What a carrier takes where. See [TransportRoute]. */
  @Convert(converter = TransportRouteConverter::class)
  @Column(name = "transport_route", length = 200)
  val route: TransportRoute = TransportRoute(),
) {

  /**
   * Whether these orders can be followed: a fallback only behind a job that runs out of work and not itself, a
   * short list of rules that each make sense, short lists of items, and a route for a carrier.
   */
  val isValid: Boolean
    get() {
      val fallbackFits = fallbackJob == null ||
        (job.takesFallback && fallbackJob != job && fallbackJob?.isFallback == true)
      val rulesFit = rules.size <= OrderRule.MAX_RULES && rules.all { it.isValid }
      val routeFits = route.isValid && (route.isSet || BestiaJob.TRANSPORT !in listOf(job, fallbackJob))

      return fallbackFits && rulesFit && careItems.isValid && gatherFilter.isValid && routeFits
    }

  companion object {
    /**
     * Goals every owned bestia gets on top of its job, whatever its species: looking after itself and getting
     * out of a fight it is losing. They are the one place orders widen the archetype, and they add no way to
     * hurt anybody. Wild mobs never get them: a mob that bolted could not be fought at all.
     */
    val SELF_CARE_GOALS = listOf("HealFromBag", "EatFromBag", "Retreat", "RestAtHome", "Shelter")

    /** The actions that carry [SELF_CARE_GOALS]. */
    val SELF_CARE_ACTIONS = listOf("healFromBag", "eatFromBag", "retreatHome", "shelter")

    /** Finishing a commission it took on for its master, whatever its job. See `BestiaDomain.Goals.HAND_OVER_COMMISSION`. */
    val COMMISSION_GOALS = listOf("HandOverCommission")
    val COMMISSION_ACTIONS = listOf("handOverCommission")

    /**
     * Joining a fight its master or another of its master's bestias is in, whatever its job. Courage and
     * [staysOutOfFights] decide whether it does; see `BestiaDomain.Goals.HELP_ALLY`.
     */
    const val HELP_ALLY_GOAL = "HelpAlly"
  }
}

/**
 * What a bestia works at while its owner is away.
 *
 * Each job names the goals it permits. The set is *intersected* with the archetype's own goals rather than
 * replacing them, so a job can never grant a creature a behaviour its species does not have — a critter told to
 * GUARD still cannot hunt, because its profile has no kill-on-sight goal to enable.
 *
 * A job's [workGoals] and [workActions] are the exception: they are added whatever the archetype. Which jobs a
 * species may take at all is its own list, see `net.bestia.zone.master.bestia.SpeciesJobs`.
 *
 * `KillAttacker` is in every job on purpose: self-defence is not an order a player gets to switch off, and an
 * owned creature that stood still while being killed would be a bug reported as one.
 */
enum class BestiaJob(
  val goalNames: Set<String>,
  val workGoals: List<String> = emptyList(),
  val workActions: List<String> = emptyList(),
  /** Whether it can run out of work, and so hand over to a fallback job. A guard and a resting bestia never do. */
  val takesFallback: Boolean = false,
  /** Whether it can be the work a bestia turns to: Rest is what it does anyway, and Follow needs its master there. */
  val isFallback: Boolean = true,
) {

  /** Roam the area around home, engage anything hostile inside it, and walk back to its middle after a fight. */
  GUARD(
    setOf("KillAttacker", "KillEnemy", "Wander", "ReturnHome"),
    workGoals = listOf("ReturnToMiddle"),
    workActions = listOf("returnToMiddle"),
  ),

  /** Stay around home and look after itself: eat and sleep as needed. The default. */
  REST(setOf("KillAttacker", "Wander", "ReturnHome", "EatVegetation", "Sleep"), isFallback = false),

  /** Collect what grows and lies around home and carry it to the master's nearest chest. */
  GATHER(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("Gather", "HaulToChest", "RestockFood"),
    workActions = listOf("collectProp", "fellTree", "haulToChest", "takeFoodFromChest"),
    takesFallback = true,
  ),

  /**
   * Work the queues of the master's stations around home that take any free crafter, and carry the products to the
   * chest next to the station.
   */
  CRAFT(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("Craft", "HaulToChest", "RestockFood"),
    workActions = listOf("claimStation", "haulToChest", "takeFoodFromChest"),
    takesFallback = true,
  ),

  /** Dig the ore below the master's mining shafts around home and carry it to the master's nearest chest. */
  MINE(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("Mine", "HaulToChest", "RestockFood"),
    workActions = listOf("claimShaft", "haulToChest", "takeFoodFromChest"),
    takesFallback = true,
  ),

  /**
   * Look after the master's devices around home, such as Mana Harvesters: take out what they made and carry it to the
   * job chest, and load them from that chest.
   */
  TEND(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("Tend", "HaulToChest", "RestockFood"),
    workActions = listOf("tendDevice", "haulToChest", "takeFoodFromChest"),
    takesFallback = true,
  ),

  /**
   * Work on the master's construction sites around home, then repair the master's buildings there, and fetch food
   * from the master's nearest chest.
   */
  BUILD(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("Build", "RestockFood"),
    workActions = listOf("buildSite", "repairStructure", "takeFoodFromChest"),
    takesFallback = true,
  ),
  /** Run the mail: take sealed sacks at the post office around home and carry them to their office. */
  COURIER(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("RunMail"),
    workActions = listOf("runMail"),
    takesFallback = true,
  ),

  /** Carry goods along its route from one of the master's chests to another, and bring food back. */
  TRANSPORT(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("Deliver", "StockFrom", "LoadUp"),
    workActions = listOf("deliver", "deliverToGuild", "stockFrom", "loadUp"),
    takesFallback = true,
  ),

  /**
   * Stay close to the master while they play, and help in their fights. Its master offline, it walks to its named
   * area, where the fallback job runs.
   */
  FOLLOW(
    setOf("KillAttacker", "Wander", "ReturnHome", "Sleep"),
    workGoals = listOf("StayNearMaster"),
    workActions = listOf("followMaster"),
    takesFallback = true,
    isFallback = false,
  );

  companion object {
    fun fromNameOrNull(name: String): BestiaJob? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
  }
}

/**
 * How a bestia meets danger, as one slider of five steps: how strongly it wants its kill goals, when it walks home
 * out of a fight, and whether it hides from a storm.
 */
enum class Courage(
  val aggression: Int,
  /** Below this share of its health it retreats home; null never. */
  val retreatBelowHealthPct: Int?,
  /** Retreats from any enemy it sees, not only once hurt. */
  val fleesOnSight: Boolean = false,
  /** Starts a fight with a foe [net.bestia.zone.ai.domain.bestia.BestiaDomain.STRONGER_FOE_LEVEL_LEAD] levels above it. */
  val takesOnStrongerFoes: Boolean = false,
  /** Stops work in a storm and takes shelter. See `BestiaDomain.Goals.SHELTER`. */
  val sheltersFromStorms: Boolean = true,
) {
  TIMID(10, retreatBelowHealthPct = 70, fleesOnSight = true),
  CAREFUL(30, retreatBelowHealthPct = 50),

  /** The archetype-neutral middle, and the default. Takes on a stronger foe only once it attacks. */
  STEADY(50, retreatBelowHealthPct = 35),
  BOLD(75, retreatBelowHealthPct = 20, takesOnStrongerFoes = true, sheltersFromStorms = false),
  BRAVE(100, retreatBelowHealthPct = null, takesOnStrongerFoes = true, sheltersFromStorms = false);

  companion object {
    fun fromNameOrNull(name: String): Courage? = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
  }
}
