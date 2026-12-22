package net.bestia.zone.master

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.Account
import net.bestia.zone.account.persistence.AccountRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.master.status.EffortValueCostCalculator
import net.bestia.zone.master.status.StatusAttribute
import net.bestia.zone.master.status.setEffortValue
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.DisplayName
import net.bestia.zone.world.ArrivalScatter
import net.bestia.zone.world.SpawnPointAvailability
import net.bestia.zone.world.WorldService
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.awt.Color
import kotlin.random.Random
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository

/**
 * Builds and persists a new [Master] row for a managed [Account] from what the player filled in on the
 * creation screen, resolving the home they picked from [SpawnPointAvailability] into a world position.
 *
 * The database half only - this never touches the ECS. The master becomes a live entity later, when the
 * player selects it and [MasterEntitySpawner] materializes the persisted row into the world.
 *
 * It can nevertheless write *entity* state, because the master's [Master.entityId] is stamped here rather
 * than at spawn: the id exists from creation onwards, so per-entity storage keyed by it - currently
 * persisted status effects - can be seeded for a master nobody has ever selected.
 */
@Component
class MasterFactory(
  private val accountRepository: AccountRepository,
  private val masterRepository: MasterRepository,
  private val availability: SpawnPointAvailability,
  private val entityIdGenerator: EntityIdGenerator,
  private val statusEffectPersistenceService: StatusEffectPersistenceService,
  private val effortValueCostCalculator: EffortValueCostCalculator,
  private val chartService: ChartService,
  private val worldService: WorldService,
  private val itemRepository: ItemRepository,
  private val inventoryService: InventoryService,
) {

  class CreateMasterData(
    val name: String,
    val hairColor: Color,
    val skinColor: Color,
    val hair: Hairstyle,
    val face: Face,
    val body: BodyType,
    val spawnPointId: Int,
    /** The account slot the master is pinned to, counted from 0. See [Master.slot]. */
    val slot: Int,
    /**
     * Starting effort value per attribute. Defaults to an even spread at the creation cap, which is
     * exactly what the budget buys - so fixtures and tests that don't care about the build get a
     * valid distribution without having to compute one.
     */
    val effortValues: Map<StatusAttribute, Int> = MasterFactory.evenlySpreadEffortValues()
  )

  /**
   * Creates a master for a managed Account entity. Does not save the Account.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  fun create(
    accountId: AccountId,
    createMasterData: CreateMasterData
  ): Master {
    val account = accountRepository.findByIdOrThrow(accountId)

    val name = DisplayName.normalizeWordsOrNull(createMasterData.name, Master.MAX_NAME_LENGTH)
      ?: throw InvalidMasterNameException()

    // Check master count limit
    val maxSlots = Account.DEFAULT_MASTER_SLOT_COUNT + account.additionalMasterSlots
    if (account.master.size >= maxSlots) {
      throw MaxMastersReachedException()
    }

    requireFreeSlot(account, createMasterData.slot, maxSlots)
    validateEffortValues(createMasterData.effortValues)
    requireModelledLook(createMasterData)

    val newMaster = Master(
      account = account,
      slot = createMasterData.slot,
      name = name,
      hairColor = createMasterData.hairColor,
      skinColor = createMasterData.skinColor,
      hair = createMasterData.hair,
      face = createMasterData.face,
      body = createMasterData.body
    )

    createMasterData.effortValues.forEach { (attribute, value) -> newMaster.setEffortValue(attribute, value) }

    // Only a home on offer now: a town that fell or flooded since the list was sent is refused.
    val candidates = availability.offered()

    // Empty only when the world has no settlement and no dry land near its first home. Reported apart from a
    // bad id because nothing the player picks could have worked.
    if (candidates.isEmpty()) {
      throw GeneralMasterException("The world offers no spawn point to place a new master at")
    }

    val spawnPoint = candidates.firstOrNull { it.id == createMasterData.spawnPointId.toLong() }
      ?: throw MasterInvalidSpawnPointException()

    newMaster.spawnPosition = spawnPoint.position
    newMaster.homeSettlementName = spawnPoint.settlementName
    // The save point is the ward stone's own tile; whoever appears there is put down around it.
    newMaster.currentPosition = arrivalNear(spawnPoint)

    // Taken from the zone's one shared generator, so this id can never collide with one the ECS hands
    // out at runtime. It is the master's entity id for the rest of its life, across every spawn.
    newMaster.entityId = entityIdGenerator.nextId()

    val savedMaster = try {
      account.master.add(newMaster)

      masterRepository.save(newMaster)
    } catch (_: DataIntegrityViolationException) {
      // Surfaces synchronously: Master's id is IDENTITY, so save() has to run the INSERT to get the id
      // rather than deferring it to flush, which is what keeps this catch able to name the actual cause.
      throw MasterNameAlreadyTakenException()
    }

    // Seeded now rather than applied in MasterEntitySpawner, which is what makes the greeting a
    // once-ever event: the spawner replays whatever is stored, and MasterIntroMarker deletes itself
    // after firing, so the second login finds nothing to replay.
    statusEffectPersistenceService.seed(savedMaster.entityId, StatusEffectId.MASTER_INTRO_MARKER)
    grantStarterChart(savedMaster, spawnPoint)
    grantStarterGear(savedMaster)
    grantStarterSupplies(savedMaster)
    fillStarterQuiver(savedMaster)

    return savedMaster
  }

  /**
   * Dresses a new master in the novice kit, worn rather than merely carried.
   *
   * Equipped straight into the container without asking [net.bestia.zone.item.equip.EquipmentService]: a
   * master at creation is level 1 with no skills, which is the definition of everything the kit requires, and
   * there is no entity to consult yet anyway. `SelectMasterHandler` re-asks the question on every login, so a
   * later edit to what these items demand still takes them off rather than grandfathering them in.
   *
   * An instance per piece rather than [InventoryService.addItem], because equipping needs the instance id -
   * the same reason the chart above is minted rather than granted.
   *
   * Failure is logged and swallowed, for the reason [grantStarterChart] gives: a missing item template is a
   * broken deployment, and refusing to create the master over it turns bad content into an unplayable account.
   */
  private fun grantStarterGear(master: Master) {
    STARTER_GEAR.forEach { (identifier, slot) ->
      val item = itemRepository.findByIdentifier(identifier)

      if (item == null) {
        LOG.error { "Starter gear item '$identifier' is not in the catalogue; master ${master.id} goes without" }
        return@forEach
      }

      val instance = inventoryService.mintInstanceForMaster(master.id, item)

      if (!inventoryService.equip(master.id, playerBestiaId = null, item.id, instance.id, slot)) {
        LOG.warn { "Master ${master.id} could not wear starter '$identifier'; it stays in their pack" }
      }
    }
  }

  /**
   * Fills a new master's pack with novice potions, enough to survive the first fights while learning how
   * combat works. Being novice-only, they stop working once the master specialises.
   *
   * Failure is logged and swallowed, for the reason [grantStarterChart] gives.
   */
  private fun grantStarterSupplies(master: Master) {
    STARTER_SUPPLIES.forEach { (identifier, amount) ->
      val item = itemRepository.findByIdentifier(identifier)

      if (item == null) {
        LOG.error { "Starter item '$identifier' is not in the catalogue; master ${master.id} goes without" }
        return@forEach
      }

      inventoryService.grantToMaster(master.id, item.id, amount)
    }
  }

  /** Points the quiver at the starter arrows, so putting the bow on is all it takes to shoot. */
  private fun fillStarterQuiver(master: Master) {
    val itemIds = STARTER_QUIVER.mapNotNull { itemRepository.findByIdentifier(it)?.id }
    inventoryService.setQuiver(master.id, playerBestiaId = null, itemIds)
  }

  /**
   * Puts a chart of the home settlement in a new master's pack.
   *
   * Charts are the *only* source of map knowledge - there is no permanent per-master atlas - so without this a
   * fresh master's map and minimap are blank, which reads as a broken window rather than as fog. How much
   * ground it covers, and why it is not a token amount, is [net.bestia.zone.cartography.CartographyConfig.starterChartRadiusMetres].
   *
   * Failure is logged and swallowed. A missing item template is a broken deployment, and refusing to create the
   * master over it would turn a blank map into an account nobody can play.
   */
  private fun grantStarterChart(master: Master, spawnPoint: SpawnPointAvailability.Offer) {
    when (val result = chartService.grantStarterChart(master.id, spawnPoint.position)) {
      is ChartService.Result.Ok -> LOG.info {
        "Master ${master.id} starts with a chart of ${result.cells} cells around ${spawnPoint.settlementName}"
      }

      is ChartService.Result.Refused -> LOG.error {
        "Master ${master.id} could not be given a starter chart (${result.error}); their map will be blank"
      }
    }
  }

  /**
   * Refuses a slot the account does not have or that already holds a master.
   *
   * Reported as a plain [GeneralMasterException] rather than getting its own error code on purpose: the
   * selection screen only lets the player click a slot it drew as empty, so only a broken or hand-crafted
   * client can land here. The detail goes to the log, since the player has no message to read. See
   * `.claude/skills/error-messages/SKILL.md`.
   */
  private fun requireFreeSlot(account: Account, slot: Int, maxSlots: Int) {
    val reason = when {
      slot !in 0 until maxSlots -> "is outside the account's $maxSlots slots"
      account.master.any { it.slot == slot } -> "already holds a master"
      else -> return
    }

    LOG.warn { "Account ${account.id} asked to create a master in slot $slot, which $reason" }
    throw GeneralMasterException("Master slot $slot $reason")
  }

  /**
   * Refuses any starting build that isn't one the creation screen could have produced: all six
   * attributes named, none below the floor, and the whole budget spent to the last point.
   *
   * No upper bound per attribute - the budget is the ceiling (see
   * [EffortValueCostCalculator.BALANCED_EFFORT_VALUE] for why an explicit cap would leave exactly one
   * legal distribution).
   *
   * Reported as a plain [GeneralMasterException] rather than getting its own error code on purpose.
   * The creation screen keeps Create disabled until the distribution is valid, so nothing a player
   * does can land here - only a broken or hand-crafted client, which has no message to read. See
   * `.claude/skills/error-messages/SKILL.md`.
   */
  private fun validateEffortValues(effortValues: Map<StatusAttribute, Int>) {
    val missing = StatusAttribute.entries.filterNot { effortValues.containsKey(it) }
    if (missing.isNotEmpty()) {
      throw GeneralMasterException("Effort value distribution is missing $missing")
    }

    val floor = EffortValueCostCalculator.MIN_EFFORT_VALUE_AT_CREATION
    val tooLow = effortValues.filterValues { it < floor }
    if (tooLow.isNotEmpty()) {
      throw GeneralMasterException("Effort values $tooLow are below the minimum of $floor")
    }

    // Every point costs at least one, so no single value can exceed the budget. Refused before pricing: the
    // price is summed point by point in Int, and a value near Int.MAX_VALUE wraps around to a legal total.
    val ceiling = EffortValueCostCalculator.CREATION_EFFORT_POINTS
    val tooHigh = effortValues.filterValues { it > ceiling }
    if (tooHigh.isNotEmpty()) {
      throw GeneralMasterException("Effort values $tooHigh are above the creation budget of $ceiling")
    }

    val spent = effortValues.values.sumOf { effortValueCostCalculator.cumulativeCost(it) }
    if (spent != EffortValueCostCalculator.CREATION_EFFORT_POINTS) {
      throw GeneralMasterException(
        "Effort value distribution $effortValues costs $spent points, " +
          "but exactly ${EffortValueCostCalculator.CREATION_EFFORT_POINTS} must be spent"
      )
    }
  }

  /** A plain [GeneralMasterException] too: the creation screen offers only the looks a body has. */
  private fun requireModelledLook(createMasterData: CreateMasterData) {
    val body = createMasterData.body

    if (createMasterData.face !in body.faces || createMasterData.hair !in body.hairstyles) {
      throw GeneralMasterException("$body cannot have ${createMasterData.face} with ${createMasterData.hair}")
    }
  }

  /** Where a new master first stands around [home]'s ward stone; see [ArrivalScatter]. */
  private fun arrivalNear(home: SpawnPointAvailability.Offer): Vec3L {
    val arrival = ArrivalScatter.pick(worldService.generated, home.position, Random.Default)

    if (arrival == home.position) {
      LOG.warn { "No dry tile found around the ward stone of '${home.settlementName}'; the master starts on it" }
    }

    return arrival
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /**
     * What a new master is created wearing, by `items.yml` identifier and the slot it goes in.
     *
     * The slot is named here rather than read off [net.bestia.zone.item.persistence.Item.equipSlot] so that a piece
     * which is re-homed in the catalogue shows up as a mismatch instead of silently being worn somewhere
     * else - a starter kit is a specific set of places on a body, not a handful of arbitrary items.
     */
    private val STARTER_GEAR = listOf(
      "novice_knife" to EquipmentSlot.RIGHT_HAND,
      "novice_shield" to EquipmentSlot.LEFT_HAND,
      "novice_helmet" to EquipmentSlot.HEAD_UPPER,
      "novice_shirt" to EquipmentSlot.ARMOR,
      "novice_boots" to EquipmentSlot.FOOTGEAR
    )

    /**
     * What a new master is created carrying, by `items.yml` identifier and amount. The torches and the other
     * novice weapons are carried, not worn: the knife stays in hand until the player picks another way to fight.
     */
    private val STARTER_SUPPLIES = listOf(
      "novice_health_potion" to 20,
      "novice_mana_potion" to 10,
      "torch" to 5,
      "novice_bow" to 1,
      "novice_sword" to 1,
      "novice_rod" to 1,
      "arrow" to 100
    )

    private val STARTER_QUIVER = listOf("arrow")

    /**
     * Every attribute at [EffortValueCostCalculator.BALANCED_EFFORT_VALUE], which costs exactly
     * [EffortValueCostCalculator.CREATION_EFFORT_POINTS] - a valid, opinion-free starting build for
     * fixtures that don't care what the master's stats are.
     */
    fun evenlySpreadEffortValues(): Map<StatusAttribute, Int> =
      StatusAttribute.entries.associateWith { EffortValueCostCalculator.BALANCED_EFFORT_VALUE }
  }
}