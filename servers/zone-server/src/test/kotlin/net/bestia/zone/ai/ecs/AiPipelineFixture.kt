package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.perception.PlaceSense
import net.bestia.zone.ai.domain.bestia.PlaceLookup
import net.bestia.zone.ai.domain.bestia.NamedPlace
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.item.mining.ShaftOre
import net.bestia.zone.battle.attack.BasicAttackResolver
import net.bestia.zone.battle.status.FarNoticed
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.GroundTrample
import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ai.core.planner.Planner
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.StateKey
import net.bestia.zone.ai.domain.bestia.BestiaRuntime
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.townsfolk.domain.Occupation
import net.bestia.zone.townsfolk.domain.TownsfolkDomain
import net.bestia.zone.townsfolk.domain.TownsfolkRuntime
import net.bestia.zone.townsfolk.ecs.IndoorRegistry
import net.bestia.zone.townsfolk.ecs.Townsfolk
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.ai.perception.BagSense
import net.bestia.zone.ai.perception.ForageSense
import net.bestia.zone.ai.perception.GatherSense
import net.bestia.zone.ai.perception.JobChestSense
import net.bestia.zone.ai.perception.StationSense
import net.bestia.zone.ai.perception.BuildSense
import net.bestia.zone.ai.perception.TendSense
import net.bestia.zone.ai.perception.CarrierRouteSense
import net.bestia.zone.ai.perception.FollowSense
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ai.domain.bestia.OpenRepair
import net.bestia.zone.ai.domain.bestia.GuildStorageDrops
import net.bestia.zone.ai.domain.bestia.StructureRepairs
import net.bestia.zone.ai.domain.bestia.DeviceTending
import net.bestia.zone.ai.domain.bestia.OpenDevice
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ai.perception.StormSense
import net.bestia.zone.crafting.station.StationWorkers
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.item.ecs.SlotStorage
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.workexp.testGatheringExp
import net.bestia.zone.workexp.testWorkExpService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PropVitality
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.prop.CollectPropIntentSystem
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.PropPromotionService
import net.bestia.zone.prop.HerbPicking
import net.bestia.zone.prop.PropRemoval
import net.bestia.zone.prop.WorldObjectDivergenceRegistry
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.ai.perception.PerceptionSystem
import net.bestia.zone.ai.perception.SenseSystem
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.item.care.TestBagCare
import net.bestia.zone.townsfolk.domain.TownsfolkDomainFixture
import net.bestia.zone.townsfolk.domain.TownsfolkProduction
import net.bestia.zone.townsfolk.perception.SettlementFood
import net.bestia.zone.townsfolk.perception.SettlementWork
import net.bestia.zone.economy.Trade
import net.bestia.zone.townsfolk.perception.SettlementSense
import net.bestia.zone.townsfolk.perception.ShelterSense
import net.bestia.zone.townsfolk.perception.ThiefSense
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.skill.SkillArchetype
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.movement.ecs.MoveSystem
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.world.anchor.SimulationAnchorIndex
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.battle.status.AttackSpeed
import net.bestia.zone.bestia.DefaultAttack
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.TestNavigation
import net.bestia.zone.aoi.EntityVisibility
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import kotlin.random.Random
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ai.domain.allAiDomains
import net.bestia.zone.session.ConnectionInfoService

/**
 * The whole AI pipeline wired for a test, without a Spring context and without a generated world.
 *
 * Both attack services are mocked rather than built. Constructing a real `AiSkillCaster` means a skill
 * repository, a strategy factory, a context factory and a job executor — none of which an AI test has an
 * opinion about. What an AI test *does* have an opinion about is whether the creature decided to attack the
 * right target by the right route, and a mock records exactly that. Damage arithmetic is the battle system's
 * business and is tested there.
 */
class AiPipelineFixture(
  tickRate: Int = 20,
  randomSeed: Long = DEFAULT_SEED,
  /**
   * Every detail tier at full rate by default, so a scenario measures behaviour rather than cadence.
   * `AiLodCadenceTest` passes the shipped factors.
   */
  throttleConfig: AiThrottleConfig = AiThrottleConfig(throttleFactor = 1, backgroundFactor = 1),
) {

  /**
   * The generator every wandering creature in this fixture draws from, seeded so a scenario is reproducible.
   *
   * Wandering used to come off `Random.Default`, which meant a scenario could pin the world, the clock and
   * the navigation and still not say where a mob would be a second later. That is not a theoretical
   * complaint: `AiLifecycleE2ETest`'s melee scenario spawns the player 6 tiles from a mob whose sight
   * reaches 8, and a single unlucky wander leg of 3 tiles or more carried the mob out of its own sight
   * radius before it could acquire the target - about one run in twelve, measured, in a fresh JVM. Once the
   * quarry is out of sight `PerceptionSystem` drops it and the mob falls back to its ordinary idle cadence,
   * which is one six-second amble every couple of minutes and will not find anybody again inside a test's
   * tick budget.
   *
   * Pass a different [randomSeed] to explore other draws; the point is that a given seed always replays.
   */
  private val random = Random(randomSeed)

  val aoi = EntityAOIService()
  val playerAoi = SimulationAnchorIndex()

  /** Accounts that hold each entity's chunk. Nobody by default, so an agent away from players is unseen. */
  val observers = mutableMapOf<EntityId, Set<AccountId>>()
  private val visibility: EntityVisibility = mockk<EntityVisibility>().also {
    every { it.observersOf(any()) } answers { observers[firstArg()] ?: emptySet() }
  }
  /** Every skill is an attack that is always ready, until a test says otherwise. */
  val skills: AiSkillCaster = mockk<AiSkillCaster>(relaxed = true).also {
    every { it.archetypeOf(any()) } returns SkillArchetype.BOLT
    every { it.isWorthCasting(any(), any(), any(), any()) } returns true
  }
  val attackExecution: AttackExecutionService = mockk(relaxed = true)
  val sharedMemory = SharedMemoryService()

  val profiles = AiProfileRegistry(allAiDomains()).apply { load() }

  /**
   * What the world calendar reports. Move it with [advanceHours]/[setDay]/[setNight] rather than by waiting:
   * a Bestia day takes eight real-world hours, so no test could ever tick its way to nightfall.
   *
   * A whole date rather than an hour, because a day has to be able to roll over. Anything that happens once
   * a day latches against `CommonKeys.DAY_INDEX` and is cleared by that number moving, so on a calendar
   * pinned to day one such a latch never clears and the behaviour cannot be tested at all.
   */
  var now: BestiaDateTime = BestiaDateTime(year = 1, month = 1, day = 1, hour = NOON, minute = 0, second = 0)

  var hourOfDay: Int
    get() = now.hour
    set(value) {
      now = now.copy(hour = value)
    }

  /**
   * A calendar the test drives. `BestiaClock` is anchored to the persisted world row and there is no world
   * here, so the only options are a fake and not testing day/night at all.
   */
  val clock: BestiaClock = mockk<BestiaClock>().also {
    every { it.now() } answers { now }
    every { it.speedFactor } returns BestiaDateTime.SPEED_FACTOR
  }

  /**
   * Whether the ground feeds a grazer. Off by default so the foraging half stays out of the way of scenarios
   * that are not about it — a mob on barren ground remembers no spots and never selects `EatVegetation`.
   */
  var grazeableGround: Boolean = false

  /**
   * Doorsteps a frightened townsperson could run to. Empty by default, so a scenario that is not about
   * fighting never has anybody make for one - see [ShelterSense].
   */
  val doorsteps = mutableListOf<Vec3L>()

  /** The settlement a point lies in, for the guards' sense of a thief still in town. Everywhere is settlement 1. */
  var townAt: (Vec3L) -> Int? = { 1 }

  /**
   * Where a hungry townsperson can buy a meal, and whether there is one to buy.
   *
   * None by default, so a scenario that is not about eating never has anybody set off for a counter -
   * see [SettlementSense].
   */
  var mealStall: SettlementFood.Stall? = null

  /**
   * What the townsperson's trade is and whether the town can supply it.
   *
   * Nobody has a recipe by default, so an ordinary scenario's shift is the plain stand-at-the-post kind.
   */
  var workshops: SettlementWork = TownsfolkDomainFixture.NO_TRADES

  /** Whether a storm rages everywhere. Off by default, so an ordinary scenario's bestias never look for a roof. */
  var storm: Boolean = false

  /** The share of its sight every creature keeps in the weather. Full by default. */
  var weatherSightShare: Double = 1.0

  /** Spots under a roof, for a sheltering bestia. None by default. */
  val roofedSpots = mutableSetOf<Vec3L>()

  /** Where the evening happens. None by default, so an ordinary scenario's people stay in. */
  var square: Vec3L? = null

  /** The real prop catalogue and claims, since whether a prop may be taken is their business, not the AI's. */
  val propKinds = PropKindRegistry().also { it.load() }
  val divergence = WorldObjectDivergenceRegistry(mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

  /** Takes a used-up prop out of the world, as the real residency does. */
  private val propResidency: WorldObjectResidencyService = mockk<WorldObjectResidencyService>().also {
    every { it.remove(any(), any()) } answers {
      aoi.removeEntityPosition(secondArg())
      firstArg<World>().destroy(secondArg())
      true
    }
  }

  /**
   * The players' structures, and what each chest holds. Empty, so a gatherer has no chest and a crafter no station
   * until a test builds one.
   */
  val structures = mutableListOf<StructureEntry>()
  val chestContents = mutableMapOf<Long, Inventory>()
  val structureRegistry: PlayerStructureRegistry = mockk<PlayerStructureRegistry>().also {
    every { it.ofKind(any()) } answers { structures.filter { entry -> entry.kind == firstArg<StaticEntityKind>() } }
    every { it.ofOwner(any()) } answers { structures.filter { entry -> entry.ownerMasterId == firstArg<Long>() } }
    every { it.waitingForOwner(any()) } answers {
      structures.filter { entry -> entry.waitsForOwner && entry.ownerMasterId == firstArg<Long>() }
    }
    every { it.of(any()) } answers { structures.firstOrNull { entry -> entry.id == firstArg<Long>() } }
    every { it.workplaceOf(any()) } answers { structures.firstOrNull { entry -> entry.workerBestiaId == firstArg<Long>() } }
    every { it.setWorker(any(), any()) } answers {
      structures.replaceAll { entry -> if (entry.id == firstArg<Long>()) entry.copy(workerBestiaId = secondArg()) else entry }
    }
    every { it.setStationContents(any(), any(), any()) } answers {
      structures.replaceAll { entry ->
        if (entry.id == firstArg<Long>()) entry.copy(queue = secondArg(), held = thirdArg()) else entry
      }
    }
  }

  /** Never dug out: a test that digs puts its own ore below a shaft. */
  val shaftOre: ShaftOre = mockk(relaxed = true)

  /** Who works which station, over [structures]. */
  val stationWorkers = StationWorkers(structureRegistry, ConnectionInfoService())
  private val chests: ChestStorages = mockk<ChestStorages>().also {
    every { it.contentsOf(any()) } answers { chestContents.getOrPut(firstArg()) { Inventory(mutableListOf()) } }
  }

  /** Database moves the test runs between ticks, as the job executor would off the tick thread. */
  private val pendingJobs = ArrayDeque<() -> Unit>()
  private val jobs: AsyncJobExecutor = mockk<AsyncJobExecutor>().also {
    every { it.trySubmit(any(), any()) } answers { pendingJobs.add(secondArg()) }
  }

  /** The world, for the handover, which is built before the world is. */
  private val worldView = object : WorldView {
    override fun <T> read(block: World.() -> T): T {
      return world.read(block)
    }

    override fun <T> modify(id: EntityId, block: World.(EntityId) -> T): T? {
      return world.modify(id, block)
    }

    override fun createEntity(configure: World.(EntityId) -> Unit): EntityId {
      return world.createEntity(configure)
    }

    override fun createEntity(id: EntityId, configure: World.(EntityId) -> Unit): EntityId {
      return world.createEntity(id, configure)
    }

    override fun post(task: World.() -> Unit) {
      world.post(task)
    }
  }

  /** Hands over whatever the giver names, as the database would. */
  val inventoryService: InventoryService = mockk<InventoryService>().also {
    every { it.transferBetweenOwners(any(), any(), any(), any(), any(), any(), any()) } answers {
      ReservedItem.stack(itemId = arg(3), amount = arg(5), weight = 1)
    }
  }

  /** Food, a bandage and a potion with their real scripts; see [TestBagCare]. */
  val bagCare = TestBagCare.create()

  // Spring collects the domain runtimes in the live server; a test names them.
  /** The masters' named places, by id. */
  val places = mutableMapOf<Long, NamedPlace>()
  val placeLookup = PlaceLookup { places[it] }

  /** What owned bestias told their masters' diaries. */
  /** Buildings a builder may repair, and who repairs which. None by default. */
  val damagedBuildings = mutableListOf<OpenRepair>()
  val repairing = mutableMapOf<EntityId, OpenRepair>()

  /** Whether a builder carries what a repair needs. */
  var hasRepairMaterials = true

  val repairs = object : StructureRepairs {
    override val reads: ComponentClassSet = emptySet()
    override val writes: ComponentClassSet = emptySet()
    override fun damagedIn(world: World, bestiaId: EntityId, area: WorkArea) = damagedBuildings.filter { area.contains(it.position) }
    override fun start(world: World, bestiaId: EntityId, repair: OpenRepair): Boolean {
      val bag = world.get(bestiaId, Inventory::class)?.getItems().orEmpty()
      val carriesNeeds = repair.needs.all { (itemId, amount) -> bag.filter { it.itemId == itemId }.sumOf { it.amount } >= amount }
      val starts = hasRepairMaterials && carriesNeeds
      if (starts) repairing[bestiaId] = repair
      return starts
    }
    override fun isRepairing(world: World, bestiaId: EntityId, repair: OpenRepair) = repairing[bestiaId] == repair
  }

  /** Devices a tender may see to, and which ones each tender saw to. None by default. */
  val devicesNeedingCare = mutableListOf<OpenDevice>()
  val tendedBy = mutableMapOf<EntityId, MutableList<Long>>()

  /** A device is seen to once: tending takes it off the list, as emptying and loading a real one would. */
  val tending = object : DeviceTending {
    override val reads: ComponentClassSet = emptySet()
    override val writes: ComponentClassSet = emptySet()
    // As the harvesters do: dust is only fetched from a chest it knows, and a device that wants nothing else waits.
    override fun needingCareIn(world: World, bestiaId: EntityId, area: WorkArea, chest: Inventory?) =
      devicesNeedingCare.filter { area.contains(it.position) }
        .map { if (chest == null) it.copy(fetch = emptyMap()) else it }
        .filter { it.hasOutput || it.fetch.isNotEmpty() }
    override fun tend(world: World, bestiaId: EntityId, device: OpenDevice): Boolean {
      tendedBy.getOrPut(bestiaId) { mutableListOf() } += device.structureId
      devicesNeedingCare.removeIf { it.structureId == device.structureId }
      return true
    }
  }

  /** The master's guild as a carrier sees it: refused by default, with no steward and an empty storage. */
  var guildStanding = GuildStorageDrops.Standing.REFUSED
  var guildSteward: GuildStorageDrops.Steward? = null
  val guildStorage = Inventory(mutableListOf())

  val guildDrops = object : GuildStorageDrops {
    override val reads: ComponentClassSet = emptySet()
    override val writes: ComponentClassSet = emptySet()
    override fun standingOf(world: World, bestiaId: EntityId) = guildStanding
    override fun stewardNear(world: World, bestiaId: EntityId, near: Vec3L) = guildSteward
    override fun whatFits(world: World, bestiaId: EntityId, goods: List<Inventory.Item>) = goods
    override fun handIn(world: World, bestiaId: EntityId, steward: GuildStorageDrops.Steward, goods: List<Inventory.Item>): Map<Long, Int> {
      val bag = world.getOrThrow(bestiaId, Inventory::class)
      return goods.associate { pile ->
        val handed = pile.itemId to pile.amount
        bag.take(pile.playerItemId, handed.second)
        guildStorage.addItem(Inventory.Item(handed.first, handed.second, pile.weight))
        handed
      }
    }
  }

  val told = mutableListOf<BestiaHappened>()
  val news = BestiaNews { told += it }

  /** Who plays which master. Nobody by default, so a follower's master is offline until a test activates one. */
  val sessions = ConnectionInfoService()

  val bestia = BestiaRuntime(
    navigation = TestNavigation.service(),
    skills = skills,
    attackExecution = attackExecution,
    basicAttacks = BasicAttackResolver(mockk(relaxed = true)),
    care = bagCare,
    promotion = PropPromotionService(divergence),
    aoi = aoi,
    handover = ItemHandover(inventoryService, jobs, worldView),
    stations = stationWorkers,
    random = random,
    news = news,
    items = mockk<ItemTemplateRegistry> { every { identifierOf(any()) } answers { "item_${firstArg<Long>()}" } },
    repairs = repairs,
    guildDrops = guildDrops,
    tending = tending,
  )

  /** Where a townsperson goes when they walk through a door. Readable, so a test can assert on it. */
  val indoors = IndoorRegistry()

  /** What the visible workers have turned out today. Readable, so a scenario can assert on it. */
  val production = TownsfolkProduction()

  val townsfolk = TownsfolkRuntime(
    navigation = TestNavigation.service(),
    indoors = indoors,
    work = object : SettlementWork {
      override fun tradeOf(business: String?) = workshops.tradeOf(business)
      override fun canSupply(settlement: Int, trade: Trade) = workshops.canSupply(settlement, trade)
      override fun supplierNear(at: Vec3L, business: String?) = workshops.supplierNear(at, business)
    },
    production = production,
    attacks = attackExecution,
    random = random,
  )

  val agentFactory = AiAgentFactory(runtimes = listOf(bestia, townsfolk), sharedMemory = sharedMemory)

  val throttle = AiThrottle(throttleConfig, playerAoi, visibility)

  private val zoneConfig = WorldRulesConfig(tickRate = tickRate)

  private val turns = AiTurns()

  /** The AI stages in pipeline order, plus movement so a decision to walk actually moves something. */
  val systems: List<System> = listOf(
    AiDetailSystem(throttle, zoneConfig, turns = turns),
    PerceptionSystem(profiles, aoi, clock, throttle, zoneConfig, FarNoticed(), weatherSight = { _, _ -> weatherSightShare }, turns = turns),
    // Spring collects the Sense beans in the live server; a test names the ones its scenario cares about.
    SenseSystem(
      listOf(
        ForageSense { grazeableGround },
        BagSense(bagCare),
        GatherSense(aoi, propKinds, divergence),
        JobChestSense(structureRegistry, chests, bagCare, news, placeLookup),
        PlaceSense(placeLookup),
        StationSense(structureRegistry, shaftOre, stationWorkers),
        BuildSense(structureRegistry, news, repairs),
        TendSense(chests, tending),
        CarrierRouteSense(structureRegistry, chests, bagCare, news, placeLookup, guildDrops),
        FollowSense(sessions, news),
        ShelterSense(aoi) { at, reach -> doorsteps.filter { it.distance(at) <= reach } },
        ThiefSense(aoi, { at -> townAt(at) }),
        StormSense(
          sky = { storm },
          roofs = { it in roofedSpots },
          doors = { at, reach -> doorsteps.filter { it.distance(at) <= reach } },
          structures = structureRegistry,
        ),
        SettlementSense(
          food = { mealStall },
          work = object : SettlementWork {
            override fun tradeOf(business: String?) = workshops.tradeOf(business)
            override fun canSupply(settlement: Int, trade: Trade) = workshops.canSupply(settlement, trade)
            override fun supplierNear(at: Vec3L, business: String?) = workshops.supplierNear(at, business)
          },
          gathering = { square },
        ),
      ),
      sharedMemory,
      throttle,
      zoneConfig,
      turns,
    ),
    AiDriveSystem(sharedMemory, clock, throttle),
    AiThinkSystem(Planner(), sharedMemory, throttle, turns = turns),
    AiActSystem(sharedMemory, zoneConfig, throttle, listOf(bestia, townsfolk), turns = turns),
    // No terrain in these scenarios, so no ground to snap to; null keeps the waypoint's own z, which is what
    // the flat test navigation produces anyway.
    MoveSystem({ null }, GroundTrample.NONE, TestNavigation.flatGround()),
    CollectPropIntentSystem(
      propKinds, divergence, PropRemoval(propKinds, divergence, propResidency), mockk(relaxed = true),
      testGatheringExp(testWorkExpService(sessions)), HerbPicking(mockk(relaxed = true), mockk(relaxed = true)),
    ),
  )

  val world: EcsWorld = testWorld(systems = systems)

  /**
   * A mob running [profileId], at [pos]. No `KnownSkills`: a default attack is not a catalogued skill.
   */
  fun spawnMob(
    profileId: String,
    pos: Vec3L,
    health: Int = 10,
    maxHealth: Int = 10,
    memory: Blackboard = Blackboard(),
    defaultAttack: DefaultAttack = DefaultAttack.MELEE,
    /** An owned bestia's orders; null for a wild mob. */
    orders: AiConfig? = null,
    skillAttacks: List<SkillAttack> = emptyList(),
  ): EntityId =
    world.createEntity { id ->
      world.add(id, Position.fromVec3(pos))
      world.add(id, Health(health, maxHealth))
      world.add(id, Speed())
      world.add(id, Animation())
      world.add(id, agentFactory.create(profiles.getOrThrow(profileId).withSkillAttacks(skillAttacks), defaultAttack, AttackSpeed.DEFAULT_SPECIES_ASPD, homePosition = pos, config = orders, memory = memory))
    }

  /**
   * A townsperson with a trade, which is a fact about the individual rather than about the archetype - so
   * it goes into the blackboard the agent is built on, exactly as `BestiaEntitySpawner` does it.
   */
  fun spawnTownsfolk(
    occupation: Occupation,
    home: Vec3L,
    post: Vec3L? = null,
    /** A prop id gives them a door to go through at night; without one they lie down where they stand. */
    homeBuilding: Long? = null,
    identity: Long = TownsfolkIdentity.of(settlement = 1, household = 0, member = 0),
  ): EntityId {
    val memory = Blackboard().apply {
      set(TownsfolkDomain.OCCUPATION, occupation, Blackboard.PERMANENT)
      post?.let { set(TownsfolkDomain.WORK_POSITION, it, Blackboard.PERMANENT) }
      homeBuilding?.let { set(TownsfolkDomain.HOME_BUILDING, it, Blackboard.PERMANENT) }
    }

    val id = spawnMob("townsfolk_commoner", home, memory = memory)
    world.add(id, Townsfolk(identity))

    return id
  }

  /** Moves the calendar on by [hours], carrying into the next day, month and year as it goes. */
  fun advanceHours(hours: Int) {
    require(hours >= 0) { "the calendar only runs forwards, was $hours" }

    var day = (now.day - 1).toLong() + (now.hour + hours) / BestiaDateTime.HOURS_PER_DAY
    val hour = (now.hour + hours) % BestiaDateTime.HOURS_PER_DAY
    var month = (now.month - 1).toLong() + day / BestiaDateTime.DAYS_PER_MONTH
    day %= BestiaDateTime.DAYS_PER_MONTH
    val year = now.year + month / BestiaDateTime.MONTHS_PER_YEAR
    month %= BestiaDateTime.MONTHS_PER_YEAR

    now = now.copy(year = year, month = month.toInt() + 1, day = day.toInt() + 1, hour = hour)
  }

  /** Moves the calendar to [hour], tomorrow if that hour has already gone by today. */
  fun advanceTo(hour: Int) {
    val delta = hour - now.hour
    advanceHours(if (delta > 0) delta else delta + BestiaDateTime.HOURS_PER_DAY)
  }

  /** Puts the world calendar into the daytime portion of the Bestia day. */
  fun setDay() {
    hourOfDay = NOON
  }

  /** Puts the world calendar into full night, which straddles midnight — see [BestiaDateTime.isNight]. */
  fun setNight() {
    hourOfDay = MIDNIGHT
  }

  fun animationOf(id: EntityId): Animation.AnimationKind =
    world.getOrThrow(id, Animation::class).currentAnimation

  /** A player entity — `Master` is what the perception system currently treats as hostile. */
  fun spawnPlayer(pos: Vec3L, health: Int = 30): EntityId {
    val id = world.createEntity { eid ->
      world.add(eid, Position.fromVec3(pos))
      world.add(eid, Health(health, health))
      world.add(eid, Master(1L))
    }
    aoi.setEntityPosition(id, pos)
    playerAoi.place(id, pos)
    return id
  }

  /** A player's bestia standing on its own, with no master anywhere near. */
  fun spawnOwnedBestia(pos: Vec3L, masterId: Long = 1L): EntityId {
    val id = world.createEntity { eid ->
      world.add(eid, Position.fromVec3(pos))
      world.add(eid, Health(30, 30))
      world.add(eid, OwnedBestia(masterId = masterId, playerBestiaId = eid))
    }
    aoi.setEntityPosition(id, pos)
    return id
  }

  /** A generated prop standing at [pos], found by an area query as a resident one is. */
  fun spawnProp(kind: StaticEntityKind, pos: Vec3L, propId: Long): EntityId {
    val id = world.createEntity { eid ->
      world.add(eid, PropPose(pos, yaw = 0f))
      world.add(eid, StaticVisual(kind, variant = 0, heightDm = 10))
      world.add(eid, PropVitality(propKinds.of(kind).maxHp))
      world.add(eid, WorldObjectIdentity(propId, latticeVersion = 1L))
    }
    aoi.setEntityPosition(id, pos, AoiLayer.STATIC)
    return id
  }

  /** A finished chest of [masterId]'s at [pos], with its prop standing. */
  fun spawnChest(pos: Vec3L, structureId: Long, masterId: Long = 1L): EntityId {
    structures.add(StructureEntry(structureId, StaticEntityKind.CHEST, masterId, ownerAccountId = null, pos, yaw = 0f))
    val contents = chests.contentsOf(structureId)

    val id = world.createEntity { eid ->
      world.add(eid, PropPose(pos, yaw = 0f))
      world.add(eid, StaticVisual(StaticEntityKind.CHEST, variant = 0, heightDm = 8))
      val chest = ChestStorage(structureId, masterId, ownerAccountId = null)
      world.add(eid, chest)
      world.add(eid, SlotStorage.ofChest(chest))
      world.add(eid, contents)
    }
    aoi.setEntityPosition(id, pos, AoiLayer.STATIC)
    return id
  }

  /** Puts an entity somewhere else with the AOI tree kept in step, which is what a walk does for real. */
  fun teleport(id: EntityId, to: Vec3L) {
    world.getOrThrow(id, Position::class).apply {
      x = to.x
      y = to.y
      z = to.z
    }
    aoi.setEntityPosition(id, to)
    if (world.has(id, Master::class)) playerAoi.place(id, to)
  }

  /** Records [attacker] having hit [victim], the signal retaliation is gated on. */
  fun recordHit(victim: EntityId, attacker: EntityId, damage: Int = 3) {
    val taken = world.get(victim, TakenDamage::class) ?: world.add(victim, TakenDamage())
    taken.addDamage(attacker, damage)
  }

  fun agentOf(id: EntityId): AiAgent = world.getOrThrow(id, AiAgent::class)

  fun goalNameOf(id: EntityId): String? = agentOf(id).currentGoal?.name

  fun positionOf(id: EntityId): Vec3L = world.getOrThrow(id, Position::class).toVec3L()

  fun distanceBetween(a: EntityId, b: EntityId): Long = positionOf(a).distance(positionOf(b))

  fun setHealth(id: EntityId, value: Int) {
    world.getOrThrow(id, Health::class).current = value
  }

  /**
   * Forces one of the 0..100 drives, so a test about what a hungry creature does need not wait out the two
   * real minutes the drive system takes to make one hungry.
   *
   * [Blackboard.PERMANENT] because that is how the drive system stores them; anything else would be evicted
   * by the TTL sweep on the next tick.
   */
  fun setDrive(id: EntityId, key: StateKey<Int>, value: Int) {
    agentOf(id).memory.set(key, value, Blackboard.PERMANENT)
  }

  fun tick(times: Int = 1, dt: Float = 1f / 20) {
    repeat(times) { tickOnce(dt) }
  }

  private fun tickOnce(dt: Float) {
    world.tick(dt)
    while (pendingJobs.isNotEmpty()) pendingJobs.removeFirst().invoke()
  }

  /**
   * Ticks until [condition] holds, up to [maxTicks], and fails the test with [describe] if it never does.
   *
   * Nearly every AI assertion needs this rather than a fixed tick count, because the pipeline is *paced*:
   * perception refreshes on a half-second schedule and each agent thinks on its own staggered period, so
   * nothing at all is decided in the first handful of ticks. Fixed counts either under-tick — asserting
   * against a blackboard perception has not filled in yet — or over-tick past the transition they meant to
   * catch, and both failures look like a broken AI rather than a badly paced test.
   */
  fun tickUntil(
    maxTicks: Int = 20 * 60,
    dt: Float = 1f / 20,
    describe: () -> String = { "condition never became true" },
    condition: () -> Boolean,
  ) {
    repeat(maxTicks) {
      if (condition()) return
      tickOnce(dt)
    }
    if (!condition()) throw AssertionError("${describe()} within $maxTicks ticks")
  }

  /** Ticks until this agent has decided on [goalName]. */
  fun tickUntilGoal(id: EntityId, goalName: String, maxTicks: Int = 20 * 60) {
    tickUntil(maxTicks, describe = { "entity $id never adopted '$goalName' (last was ${goalNameOf(id)})" }) {
      goalNameOf(id) == goalName
    }
  }

  /** What [key] currently says on this agent's own board, for asserting a latch directly. */
  fun <T> beliefOf(id: EntityId, key: StateKey<T>): T? {
    return agentOf(id).memory.get(key)
  }

  companion object {
    /**
     * An arbitrary but fixed seed, so every scenario that does not care replays identically anyway.
     *
     * Arbitrary is the point: it is not tuned to make any particular assertion pass, so a scenario that only
     * holds for this one draw is a scenario that was never really testing what it claimed.
     */
    const val DEFAULT_SEED = 20260914L

    /** Comfortably inside full day, which runs from dawn's end to dusk's start. */
    private const val NOON = 12

    /** Comfortably inside full night, which runs from before midnight to [BestiaDateTime.NIGHT_END_HOUR]. */
    private const val MIDNIGHT = 0
  }
}
