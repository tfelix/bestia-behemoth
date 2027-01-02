package net.bestia.zone.crafting

import net.bestia.zone.entity.GameMetrics
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.protocol.OperationSuccessProto.OpSuccess
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.util.PlayerBestiaId
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.battle.ecs.skill.Crafting
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.enchant.HeldItemEnchantment
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.economy.CoinReserve
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.MintYield
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.item.ecs.grantItems
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.persistence.ItemInstance
import net.bestia.zone.item.stat.ItemLevel
import net.bestia.zone.item.stat.ItemRoll
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.stat.ItemStatRoller
import net.bestia.zone.item.stat.StatValue
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OperationSuccessSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.prop.Campfire
import net.bestia.zone.crafting.recycle.ItemRecycling
import net.bestia.zone.crafting.recycle.RecycleYield
import net.bestia.zone.crafting.station.StationMotion
import net.bestia.zone.crafting.station.StationStateSender
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import java.time.Clock
import net.bestia.zone.crafting.ecs.KnownRecipes
import net.bestia.zone.crafting.discovery.BlueprintPoints
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.status.scripts.GloriaGrace
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.world.WorldService
import net.bestia.zone.entity.StaticEntityKind
import org.springframework.stereotype.Service
import kotlin.math.roundToInt
import kotlin.random.Random
import net.bestia.zone.casting.RecipeOffering
import net.bestia.zone.workexp.WorkExpService

/**
 * Everything a craft is: what a crafter can make here, starting one, and what happens when it resolves.
 *
 * ### A master or its bestia crafts
 *
 * Every skill in the Craftsman and Blacksmith trees is a *master* skill, so the skill levels and the known
 * blueprints always come from the master. Whoever does the work brings their own hands: their DEX and WIL, their
 * bag and their container. A bestia never crafts out of its owner's bag. See [Crafters].
 *
 * ### The ECS inventory is the authority inside the tick; the database catches up
 *
 * [resolve] runs on the tick thread from [net.bestia.zone.crafting.ecs.CraftingSystem], where a transaction
 * would stall the whole simulation. So it checks and mutates the live [Inventory] component synchronously and
 * hands the durable write to [AsyncJobExecutor] keyed on the master id - exactly the shape
 * `ObtainItemIntentSystem.schedulePersist` uses, and the per-key ordering is what keeps two crafts a second
 * apart from landing out of order.
 *
 * The outcome of a craft is applied by that keyed job only once the durable take of the inputs has committed:
 * granting it first would create the crafted item whenever the two inventories disagree about the materials.
 *
 * The crafted item itself is granted through [ObtainItemIntent.CreateItemIntent] rather than written here, so
 * it goes through the one path that already checks carry capacity and persists the grant.
 */
@Service
class CraftingService(
  private val recipes: RecipeRegistry,
  private val bonuses: CraftBonusService,
  private val inventoryService: InventoryService,
  private val structures: PlayerStructureService,
  private val outMessageProcessor: OutMessageProcessor,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldView: WorldView,
  private val itemTemplates: ItemTemplateRegistry,
  private val commodities: CommodityItems,
  private val reserve: CoinReserve,
  private val itemStats: ItemStatCatalog,
  private val roller: ItemStatRoller,
  private val worldService: WorldService,
  private val crafters: Crafters,
  private val carvingTableContents: CarvingTableContents,
  private val blueprintPoints: BlueprintPoints,
  private val structureRegistry: PlayerStructureRegistry,
  private val stationStates: StationStateSender,
  private val workExp: WorkExpService,
  private val recycling: ItemRecycling,
  private val mintYield: MintYield = MintYield(EconomyConfig()),
  private val metrics: GameMetrics = GameMetrics(),
  private val clock: Clock = Clock.systemUTC(),
  private val random: Random = Random.Default,
  private val customs: StationCustoms = StationCustoms.NONE,
  private val gameLog: GameLog = GameLog.SILENT,
) : RecipeOffering {

  /** A crafting skill was cast: open the window with that skill picked. */
  override fun offerRecipes(world: World, casterId: EntityId, skillId: Long) {
    openCrafting(world, casterId, casterId, skillId)
  }

  /**
   * Opens the window where [crafterId] stands, with [skillId] shown first, or no skill when it is [NO_SKILL].
   *
   * A picked skill opens at its own station when one is in range, and as Handiwork otherwise, which is where
   * the kit for that station is made. With no skill picked, any station in range will do.
   */
  fun openCrafting(world: World, crafterId: EntityId, masterEntityId: EntityId, skillId: Long) {
    val position = world.get(crafterId, Position::class)?.toVec3L()
    val candidates = if (skillId == NO_SKILL) recipes.stations() else recipes.stationsOf(skillId)
    val stationId = position?.let { at -> candidates.firstNotNullOfOrNull { structures.stationNear(world, at, it) } }
    val structureId = stationId?.let { world.get(it, PlayerStructureIdentity::class)?.structureId }

    offer(world, crafterId, masterEntityId, structureId?.let(structureRegistry::of), skillId)
  }

  /**
   * Opens the window for a station the crafter clicked or tended. Unlike [openCrafting] this opens at a cold
   * campfire too, so the player sees that it needs wood. A station out of reach opens the window where the
   * crafter stands instead.
   */
  fun openAtStructure(
    world: World,
    crafterId: EntityId,
    masterEntityId: EntityId,
    structureId: Long,
    stationEntityId: EntityId = 0,
  ) {
    val station = structureRegistry.of(structureId)
    val at = world.get(crafterId, Position::class)?.toVec3L()
    if (station == null || at == null || at.distance(station.position) > PlayerStructureService.RANGE_TILES) {
      return openCrafting(world, crafterId, masterEntityId, NO_SKILL)
    }

    offer(world, crafterId, masterEntityId, station, NO_SKILL, stationEntityId)
  }

  /**
   * Sends every recipe this crafter can work at [station] (null: Handiwork), of every skill they know.
   *
   * Lists a recipe the crafter cannot currently afford, deliberately: a recipe you have no materials for is
   * what tells you what to go and gather, and hiding it would make the tree look empty. What it does *not* list
   * is a recipe whose skill rank is too low, or whose output is above the tier this crafter can reach - those are
   * not near-misses, they are somewhere else entirely.
   */
  private fun offer(
    world: World,
    crafterId: EntityId,
    masterEntityId: EntityId,
    station: StructureEntry?,
    selectedSkillId: Long,
    stationEntityId: EntityId = 0,
  ) {
    val accountId = world.get(crafterId, Account::class)?.accountId ?: return
    val crafter = crafters.of(world, crafterId, masterEntityId) ?: return
    val known = crafter.skills
    val inventory = world.get(crafterId, Inventory::class)

    val offered = recipes.forStation(station?.kind)
      .filter { known?.knowsSkill(it.requiredSkillId, it.requiredSkillLevel) == true }
      .filter { crafter.knowsBlueprint(it) }
      // Only a producing recipe can be judged here: the tier that matters for the other three is the tier of
      // the item the player has not picked yet, so those are checked when the craft is asked for.
      .filter { it.needsTarget || withinReach(known, it, outputLevelOf(it)) }
      .map { recipe -> describe(recipe, known, inventory, attributesOf(world, crafterId)) }

    val carvingTable = station?.takeIf { it.kind == StaticEntityKind.CARVING_TABLE }
    val window = CraftableRecipesSMSG(
      skillId = selectedSkillId,
      station = station?.kind,
      recipes = offered,
      structureId = station?.id ?: 0,
      fuelSeconds = station?.burnsOutAt?.let { Campfire.secondsLeft(it, clock.instant()) } ?: 0,
      stationEntityId = stationEntityId,
    )

    // The Bestias come from the database, so the window waits for them off the tick.
    val masterId = crafter.master.masterId
    if (carvingTable != null) {
      val etchSecondsPerLevelSquared = offered.firstOrNull { it.effect == RecipeEffect.ETCH_ESSENCE }
        ?.let { bonuses.craftSeconds(known, recipes.of(it.recipeId)!!, bestiaLevel = 1) } ?: 0f
      asyncJobExecutor.submit(masterId) {
        val contents = carvingTableContents.load(carvingTable.id, masterId, etchSecondsPerLevelSquared)
        outMessageProcessor.sendToPlayer(accountId, window.copy(carvingTable = contents))
      }
    } else {
      outMessageProcessor.sendToPlayer(accountId, window)
    }

    station?.let { stationStates.send(world, it) }
  }

  /**
   * Whether [recipe] may go into a station's queue for this crafter. Only a recipe that makes something does: one
   * that works on an item needs that item in the crafter's hands.
   *
   * @return the refusal to send back, or null when it may
   */
  fun refusalToQueue(crafter: Crafters.Crafter, recipe: Recipe): OpError? {
    if (recipe.needsTarget) return OpError.CRAFT_NOT_POSSIBLE

    val known = crafter.skills
    if (known?.knowsSkill(recipe.requiredSkillId, recipe.requiredSkillLevel) != true || !crafter.knowsBlueprint(recipe)) {
      return OpError.CRAFT_NOT_POSSIBLE
    }

    return if (withinReach(known, recipe, outputLevelOf(recipe))) null else OpError.CRAFT_ITEM_TOO_ADVANCED
  }

  /** How long [recipe] takes this crafter. */
  fun craftSecondsFor(crafter: Crafters.Crafter, recipe: Recipe): Float {
    return bonuses.craftSeconds(crafter.skills, recipe)
  }

  /**
   * Rolls one item of a station's queue. Its inputs were paid into the station when it was queued, so there is
   * nothing to take here: the caller spends them whichever way the roll goes. [workerId] brings the DEX and WIL
   * and the bag the item goes into, [crafter] the skills and blueprints. Whether they suffice is up to the caller,
   * see [refusalToQueue].
   */
  fun produceFromStation(world: World, workerId: EntityId, crafter: Crafters.Crafter, recipe: Recipe) {
    val known = crafter.skills
    val mint = mintOf(recipe, known)
    val accountId = world.get(workerId, Account::class)?.accountId
    val masterId = crafter.master.masterId
    val chance = bonuses.successChance(known, recipe, attributesOf(world, workerId), itemLevel = outputLevelOf(recipe) ?: 0)

    if (random.nextFloat() <= chance) {
      val provenance = ItemProvenance(crafterName = crafter.master.name, worldName = worldService.record.name)
      val roll = rollOutput(recipe, known, GloriaGrace.rollChanceBonusOf(world, workerId))
      succeed(
        world, workerId, accountId, masterId, crafter.playerBestiaId, recipe, null, mint, chance, roll, provenance,
        craftSecondsFor(crafter, recipe)
      )
    } else {
      fail(world, workerId, accountId, masterId, crafter.playerBestiaId, recipe, null, known, craftSecondsFor(crafter, recipe))
    }
  }

  /**
   * Validates a craft and starts its timer. Nothing is spent yet - see [Crafting].
   *
   * @return the refusal to send back, or null when the craft is now under way
   */
  fun start(
    world: World,
    entityId: EntityId,
    recipeId: Long,
    targetUniqueId: Long,
    masterEntityId: EntityId = entityId,
    repeats: Int = 0,
  ): OpError? {
    // An etching or a binding takes hours and runs at its station, see the etching and artificer slices.
    val recipe = recipes.of(recipeId)?.takeUnless { it.runsOnItsOwn } ?: return OpError.CRAFT_NOT_POSSIBLE

    if (world.get(entityId, Crafting::class) != null) {
      return OpError.CRAFT_ALREADY_IN_PROGRESS
    }

    val crafter = crafters.of(world, entityId, masterEntityId)
    if (crafter == null) {
      LOG.debug { "Entity $entityId is neither master $masterEntityId nor one of its bestias and cannot craft" }
      return OpError.CRAFT_NOT_POSSIBLE
    }

    val known = crafter.skills
    if (known?.knowsSkill(recipe.requiredSkillId, recipe.requiredSkillLevel) != true) {
      return OpError.CRAFT_NOT_POSSIBLE
    }

    if (!crafter.knowsBlueprint(recipe)) {
      return OpError.CRAFT_NOT_POSSIBLE
    }

    val stationId = recipe.station?.let { station ->
      val position = world.get(entityId, Position::class)?.toVec3L() ?: return OpError.CRAFT_NOT_POSSIBLE
      val stationId = structures.stationNear(world, position, station) ?: return OpError.CRAFT_NOT_POSSIBLE
      customs.stationWorked(world, masterEntityId, position)
      stationId
    }

    val inventory = world.get(entityId, Inventory::class) ?: return OpError.CRAFT_NOT_POSSIBLE

    val target = if (recipe.needsTarget) {
      targetFor(recipe, inventory, targetUniqueId, known) ?: return OpError.CRAFT_NOT_POSSIBLE
    } else {
      null
    }
    if (!withinReach(known, recipe, target?.effectiveLevel ?: outputLevelOf(recipe))) {
      return OpError.CRAFT_ITEM_TOO_ADVANCED
    }

    // Checked at the start as well as at the end, so a player is told now rather than after waiting out a
    // craft that was never going to resolve.
    if (!holdsInputs(recipe, inventory)) {
      return OpError.CRAFT_MISSING_MATERIALS
    }

    world.add(
      entityId,
      Crafting(
        recipeId = recipe.id,
        targetUniqueId = if (recipe.needsTarget) targetUniqueId else 0L,
        totalSeconds = craftSecondsOf(known, recipe, target),
        masterEntityId = masterEntityId.takeIf { it != entityId },
        // A failed upgrade or slot cut can destroy its target, so only a recipe that makes something repeats.
        remainingRepeats = if (recipe.needsTarget) 0 else repeats.coerceIn(0, MAX_REPEATS),
        rollChanceBonus = GloriaGrace.rollChanceBonusOf(world, entityId),
        work = StationMotion.of(recipe.station),
        station = stationId?.let { world.get(it, PropPose::class)?.position },
      )
    )

    return null
  }

  /**
   * Spends the inputs, rolls, and applies whatever the recipe does.
   *
   * Everything is re-checked here rather than trusted from [start]: a craft takes seconds, and in that time the
   * materials can be dropped, the target traded away or the station knocked down. The inputs are spent *before*
   * the roll and are never returned, which is the entire risk in a craft and the reason the success tables in
   * the design docs are worth anything.
   *
   * A craft with repeats left starts the next one right away. A refusal ends the batch.
   */
  fun resolve(world: World, entityId: EntityId, crafting: Crafting) {
    val recipe = recipes.of(crafting.recipeId) ?: return
    val accountId = world.get(entityId, Account::class)?.accountId
    val crafter = crafters.of(world, entityId, crafting.masterEntityId ?: entityId) ?: return
    val masterId = crafter.master.masterId
    val playerBestiaId = crafter.playerBestiaId
    val inventory = world.get(entityId, Inventory::class) ?: return
    val known = crafter.skills

    val target = if (recipe.needsTarget) {
      targetFor(recipe, inventory, crafting.targetUniqueId, known)
        ?: return refuse(accountId, OpError.CRAFT_NOT_POSSIBLE)
    } else {
      null
    }

    // Re-checked here as well as at the start, because an upgrade landing mid-craft raises the target's
    // effective tier - so a smith can be exactly at their ceiling when they begin and past it when they finish.
    val tier = target?.effectiveLevel ?: outputLevelOf(recipe)
    if (!withinReach(known, recipe, tier)) {
      return refuse(accountId, OpError.CRAFT_ITEM_TOO_ADVANCED)
    }

    val mint = mintOf(recipe, known)

    val inputs = required(recipe)
    val taken = takeInputs(inventory, inputs) ?: return refuse(accountId, OpError.CRAFT_MISSING_MATERIALS)

    val attributes = attributesOf(world, entityId)
    val chance = if (recipe.effect == RecipeEffect.RECYCLE) {
      bonuses.recycleChance(known, attributes, target!!.itemLevel)
    } else {
      bonuses.successChance(known, recipe, attributes, itemLevel = outputLevelOf(recipe) ?: 0)
    }
    val succeeded = random.nextFloat() <= chance
    val roll = if (succeeded) rollOutput(recipe, known, crafting.rollChanceBonus) else null
    val provenance = ItemProvenance(crafterName = crafter.master.name, worldName = worldService.record.name)

    asyncJobExecutor.submit(masterId) {
      if (!inventoryService.consumeAll(masterId, inputs.toList(), playerBestiaId)) {
        LOG.warn { "Master $masterId lost the inputs of ${recipe.identifier} in the database; giving them back" }
        worldView.modify(entityId) { id -> taken.forEach { get(id, Inventory::class)?.addItem(it) } }
        return@submit refuse(accountId, OpError.CRAFT_MISSING_MATERIALS)
      }

      val applied = worldView.modify(entityId) { id ->
        if (succeeded) {
          succeed(
            this, id, accountId, masterId, playerBestiaId, recipe, target, mint, chance, roll, provenance,
            crafting.totalSeconds,
          )
        } else {
          fail(this, id, accountId, masterId, playerBestiaId, recipe, target, known, crafting.totalSeconds)
        }
      }
      if (applied == null) {
        LOG.warn { "Master $masterId left the world before ${recipe.identifier} resolved; its inputs are spent" }
      }
    }

    if (crafting.remainingRepeats > 0) startNext(world, entityId, accountId, crafting)
  }

  /** The inputs of the craft just resolved are already off the live inventory, so this checks what is left. */
  private fun startNext(world: World, entityId: EntityId, accountId: Long?, crafting: Crafting) {
    val denial = start(
      world = world,
      entityId = entityId,
      recipeId = crafting.recipeId,
      targetUniqueId = crafting.targetUniqueId,
      masterEntityId = crafting.masterEntityId ?: entityId,
      repeats = crafting.remainingRepeats - 1
    )

    if (denial != null) refuse(accountId, denial)
  }

  private fun succeed(
    world: World,
    entityId: EntityId,
    accountId: Long?,
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    recipe: Recipe,
    target: TargetState?,
    mint: Mint?,
    chance: Float,
    roll: ItemRoll?,
    provenance: ItemProvenance,
    craftSeconds: Float,
  ) {
    val inventory = world.get(entityId, Inventory::class) ?: return
    metrics.crafted(GameMetrics.Craft.SUCCESS)

    when (recipe.effect) {
      RecipeEffect.PRODUCE -> {
        val output = recipe.output ?: return
        // Through the intent rather than written here, so the grant goes through the one path that checks carry
        // capacity and persists - see the class note.
        val crafted = ObtainItemIntent.CreateItemIntent(
          itemId = output.itemId,
          amount = mint?.struck ?: output.amount,
          roll = roll,
          provenance = provenance
        )
        world.grantItems(entityId, listOf(crafted))
        val made = (mint?.struck ?: output.amount).toLong()
        gameLog.record(GameEvent(GameEventKind.CRAFT, masterId, itemId = output.itemId, amount = made))

        // Booked even if the grant overflows onto the ground: the coin exists in the world either way.
        mint?.let { reserve.mint(goldValue = it.goldValue.toDouble(), struck = it.struck.toDouble()) }
      }

      RecipeEffect.ADD_SLOT -> applyToTarget(inventory, masterId, playerBestiaId, target!!.withSlots(target.slots + 1))
      RecipeEffect.UPGRADE -> {
        val upgraded = target!!.copy(upgradeLevel = target.upgradeLevel + 1)
        applyToTarget(inventory, masterId, playerBestiaId, upgraded)
        gameLog.record(
          GameEvent(
            GameEventKind.ITEM_UPGRADED, masterId, itemId = upgraded.itemId, itemInstanceId = upgraded.uniqueId,
            amount = upgraded.upgradeLevel.toLong(),
          )
        )
      }
      RecipeEffect.REPAIR ->
        applyToTarget(inventory, masterId, playerBestiaId, target!!.copy(durability = target.maxDurability))
      RecipeEffect.RECYCLE -> recycle(world, entityId, inventory, masterId, playerBestiaId, target!!)
      RecipeEffect.ETCH_ESSENCE -> error("${recipe.identifier} is an etching, which runs at its Carving Table")
      RecipeEffect.BIND_ENCHANTMENT -> error("${recipe.identifier} is a binding, which runs at its Enchantment Altar")
    }

    LOG.debug { "Master $masterId completed ${recipe.identifier} (${(chance * 100).roundToInt()}% chance)" }
    workExp.award(world, entityId, craftSeconds.toDouble())
    accountId?.let { outMessageProcessor.sendToPlayer(it, OperationSuccessSMSG(OpSuccess.CRAFT_SUCCEEDED)) }
  }

  /**
   * A failed craft. The materials are already gone. A failed recycling takes its item and gives nothing back, and
   * a failed rune-slot cut may take the item with it.
   */
  private fun fail(
    world: World,
    entityId: EntityId,
    accountId: Long?,
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    recipe: Recipe,
    target: TargetState?,
    known: KnownSkills?,
    craftSeconds: Float,
  ) {
    val inventory = world.get(entityId, Inventory::class)
    if (recipe.effect == RecipeEffect.RECYCLE && target != null && inventory != null) {
      destroyTarget(inventory, masterId, playerBestiaId, target)
      // The work was done either way.
      workExp.award(world, entityId, craftSeconds.toDouble())

      LOG.debug { "A failed recycling destroyed instance ${target.uniqueId} of master $masterId" }
      metrics.crafted(GameMetrics.Craft.ITEM_DESTROYED)
      return refuse(accountId, OpError.CRAFT_ITEM_DESTROYED)
    }

    if (recipe.effect == RecipeEffect.ADD_SLOT && target != null && inventory != null &&
      random.nextFloat() <= bonuses.destroyChance(known)
    ) {
      destroyTarget(inventory, masterId, playerBestiaId, target)

      LOG.debug { "A failed slot cut destroyed instance ${target.uniqueId} of master $masterId" }
      metrics.crafted(GameMetrics.Craft.ITEM_DESTROYED)
      return refuse(accountId, OpError.CRAFT_ITEM_DESTROYED)
    }

    LOG.debug { "Master $masterId failed ${recipe.identifier}" }
    metrics.crafted(GameMetrics.Craft.FAILED)
    refuse(accountId, OpError.CRAFT_FAILED)
  }

  private fun refuse(accountId: Long?, code: OpError) {
    accountId?.let { outMessageProcessor.sendToPlayer(it, OperationErrorSMSG(code)) }
  }

  /** Null for an output without a template: it rolls nothing and keeps its template's level. */
  private fun rollOutput(recipe: Recipe, known: KnownSkills?, chanceBonus: Int): ItemRoll? {
    val output = recipe.output ?: return null
    val sheet = itemStats.sheetOf(output.itemId)
    if (recipe.effect != RecipeEffect.PRODUCE || sheet.randomStats == null) return null

    return roller.roll(sheet, bonuses.rollCap(known, recipe, mainMaterialLevel(recipe)), chanceBonus)
  }

  /** The level of the input the recipe needs most of: the iron of an iron sword, not its coal. */
  private fun mainMaterialLevel(recipe: Recipe): Int {
    val main = recipe.inputs.maxByOrNull { it.amount } ?: return 1

    return itemTemplates.baseLevelOf(main.itemId) ?: 1
  }

  /**
   * Mirrors the new state onto the live inventory and schedules the durable write.
   *
   * The two halves cannot be one call: the ECS copy is what the client sees this tick, and the row is what
   * survives a restart. A write that only did the second would show the player nothing until they logged out.
   */
  private fun applyToTarget(inventory: Inventory, masterId: Long, playerBestiaId: PlayerBestiaId?, updated: TargetState) {
    inventory.updateInstanceState(
      uniqueId = updated.uniqueId,
      durability = updated.durability,
      slots = updated.slots,
      upgradeLevel = updated.upgradeLevel,
      itemLevel = updated.itemLevel
    )

    asyncJobExecutor.submit(masterId) {
      inventoryService.updateInstance(masterId, updated.uniqueId, playerBestiaId) { instance -> updated.writeOnto(instance) }
    }
  }

  /**
   * Gives back part of what made the target, then destroys it. The materials go through the one path that checks
   * carry capacity, like any crafted item; they are plain piles with no maker.
   */
  private fun recycle(
    world: World,
    entityId: EntityId,
    inventory: Inventory,
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    target: TargetState,
  ) {
    val breakdown = checkNotNull(recycling.breakdownOf(target.itemId)) { "targetFor let an unrecyclable item through" }
    val share = RecycleYield.reclaimShare(target.itemLevel, attributesOf(world, entityId))
    val grants = RecycleYield.materialsOf(breakdown, share, random)
      .map { ObtainItemIntent.CreateItemIntent(itemId = it.itemId, amount = it.amount) }

    world.grantItems(entityId, grants)
    destroyTarget(inventory, masterId, playerBestiaId, target)
  }

  private fun destroyTarget(inventory: Inventory, masterId: Long, playerBestiaId: PlayerBestiaId?, target: TargetState) {
    inventory.removeByUniqueId(target.uniqueId)
    asyncJobExecutor.submit(masterId) { inventoryService.destroyInstance(masterId, target.uniqueId, playerBestiaId) }
  }

  /** A recycling takes half as long as making the item did, before the crafter's time reduction. */
  private fun craftSecondsOf(known: KnownSkills?, recipe: Recipe, target: TargetState?): Float {
    val breakdown = target?.takeIf { recipe.effect == RecipeEffect.RECYCLE }?.let { recycling.breakdownOf(it.itemId) }
    val timed = breakdown?.let { recipe.copy(craftSeconds = it.craftSeconds) } ?: recipe

    return bonuses.craftSeconds(known, timed)
  }

  /**
   * The held item a targeted recipe may work on, or null when it is not a legal target.
   *
   * Read off the live [Inventory] rather than the database, both because this runs on the tick thread and
   * because the ECS copy is the one the player is looking at. A worn item is not in scope: the inventory
   * component keeps it listed but flagged, and every effect here refuses it - you take gear off to work on it.
   */
  private fun targetFor(
    recipe: Recipe,
    inventory: Inventory,
    uniqueId: Long,
    known: KnownSkills?
  ): TargetState? {
    if (uniqueId == 0L) return null

    val held = inventory.getItems().firstOrNull { it.uniqueId == uniqueId } ?: return null
    if (held.equipped) return null
    // A half-burnt torch: once repaired it would be unused again and fold back into its pile as a fresh one.
    if (itemTemplates.templateOf(held.itemId)?.stackable == true) return null

    // Null for an item the catalogue does not know, which `withinReach` then refuses outright.
    val baseLevel = itemTemplates.baseLevelOf(held.itemId) ?: return null
    val stats = itemStats.sheetOf(held.itemId).fixedStats() + held.rolledStats

    val state = TargetState(
      uniqueId = uniqueId,
      itemId = held.itemId,
      durability = held.durability,
      maxDurability = held.maxDurability,
      slots = held.slots,
      upgradeLevel = held.upgradeLevel,
      // A copy made before item levels has none stored, so it is worked out the same way a roll would.
      itemLevel = held.itemLevel.takeIf { it > 0 } ?: ItemLevel.of(baseLevel, stats, held.slots),
      baseLevel = baseLevel,
      stats = stats
    )

    return when (recipe.effect) {
      // Nothing to repair is a refusal rather than a no-op craft: it would take the materials for nothing.
      RecipeEffect.REPAIR -> state.takeIf { it.maxDurability > 0 && it.durability < it.maxDurability }

      RecipeEffect.ADD_SLOT -> state.takeIf { it.slots < bonuses.maxSlots(known) }

      RecipeEffect.UPGRADE -> state.takeIf { it.upgradeLevel < MAX_UPGRADE_LEVEL }

      RecipeEffect.RECYCLE -> state.takeIf { recycledHere(held.itemId, recipe) }

      RecipeEffect.PRODUCE, RecipeEffect.ETCH_ESSENCE, RecipeEffect.BIND_ENCHANTMENT -> null
    }
  }

  /** Each RECYCLE recipe names one station, and only takes the gear that is made there. */
  private fun recycledHere(itemId: Long, recipe: Recipe): Boolean {
    val breakdown = recycling.breakdownOf(itemId) ?: return false
    return breakdown.station == recipe.station
  }

  private fun attributesOf(world: World, entityId: EntityId): StatusValues? =
    world.get(entityId, CombatStats::class)?.values?.attributes


  /**
   * Whether a crafter at these skill levels may touch an item of [itemLevel] through [recipe].
   *
   * An unknown tier is *out* of reach rather than trivially in it: a recipe naming an item the catalogue does
   * not have is a content error, and the safe reading of a content error is not "the easiest possible item".
   */
  private fun withinReach(known: KnownSkills?, recipe: Recipe, itemLevel: Int?): Boolean {
    if (itemLevel == null) return false

    return itemLevel <= bonuses.maxItemLevel(known, recipe)
  }

  /** The tier of what [recipe] makes, or null when it makes nothing or names an unknown item. */
  private fun outputLevelOf(recipe: Recipe): Int? =
    recipe.output?.let { itemTemplates.baseLevelOf(it.itemId) }

  /**
   * The coin a mint strikes for this crafter, or null for a recipe that makes things rather than money.
   *
   * Recognised by the output being the coin item rather than by naming the recipe, so a second mint - a different
   * denomination, a faction's own coin - is booked against the ground without anybody remembering to add it here.
   * The recipe's output is the bar's whole gold; the crafter's level of the recipe's skill decides how much of it
   * becomes coin.
   */
  private fun mintOf(recipe: Recipe, known: KnownSkills?): Mint? {
    val output = recipe.output ?: return null
    val coin = commodities.coinItemId() ?: return null
    if (output.itemId != coin) return null

    val mintingLevel = known?.levelOf(recipe.requiredSkillId) ?: 0

    return Mint(goldValue = output.amount, struck = mintYield.coinsFrom(output.amount, mintingLevel))
  }

  private class Mint(val goldValue: Int, val struck: Int)

  private fun holdsInputs(recipe: Recipe, inventory: Inventory): Boolean =
    required(recipe).all { (itemId, amount) -> heldAmount(inventory, itemId) >= amount }

  /** Takes the inputs off the live inventory and answers what was taken, or null if any is short. */
  private fun takeInputs(inventory: Inventory, inputs: Map<Long, Int>): List<Inventory.Item>? {
    if (inputs.any { (itemId, amount) -> heldAmount(inventory, itemId) < amount }) return null

    return inputs.flatMap { (itemId, amount) ->
      checkNotNull(inventory.takeAcrossPiles(itemId, amount)) { "Held $itemId was counted but could not be taken" }
    }
  }

  private fun required(recipe: Recipe): Map<Long, Int> {
    return recipe.inputTotals
  }

  /**
   * How many of [itemId] the crafter holds, counting only stackable piles.
   *
   * Instance slots are excluded on purpose: `InventoryService.consumeAll` can only take from stacks, so
   * counting a unique sword towards a recipe's iron would let a craft pass the check here and then throw when
   * the durable half could not honour it.
   */
  private fun heldAmount(inventory: Inventory, itemId: Long): Int =
    inventory.getItems().filter { it.itemId == itemId && it.isStackable }.sumOf { it.amount }

  private fun describe(
    recipe: Recipe,
    known: KnownSkills?,
    inventory: Inventory?,
    attributes: StatusValues?
  ): CraftableRecipesSMSG.CraftableRecipe = CraftableRecipesSMSG.CraftableRecipe(
    recipeId = recipe.id,
    skillId = recipe.requiredSkillId,
    effect = recipe.effect,
    outputItemId = recipe.output?.itemId?.toInt() ?: 0,
    outputAmount = recipe.output?.amount ?: 0,
    inputs = recipe.inputs.map { input ->
      CraftableRecipesSMSG.Input(
        itemId = input.itemId.toInt(),
        amount = input.amount,
        held = inventory?.let { heldAmount(it, input.itemId) } ?: 0
      )
    },
    // Zero for a recycling: its chance and time depend on the item picked, which this list does not know.
    successPermille = if (recipe.effect == RecipeEffect.RECYCLE) 0 else {
      (bonuses.successChance(known, recipe, attributes, itemLevel = outputLevelOf(recipe) ?: 0) * 1000).roundToInt()
    },
    craftMillis = if (recipe.effect == RecipeEffect.RECYCLE) 0 else {
      (bonuses.craftSeconds(known, recipe) * 1000).roundToInt()
    },
    reliableBestiaLevel = if (recipe.etches) bonuses.reliableBestiaLevel(known) else 0,
    binds = recipe.binding?.let { bound -> HeldItemEnchantment.altar(bound.enchantment.bound(bound.tier)) },
    point = blueprintPoints.pointOf(recipe.id)
  )

  /**
   * The per-instance state a targeted craft reads and writes, snapshotted off the live inventory.
   *
   * A value rather than the [ItemInstance] itself, because the instance row cannot be touched from the tick
   * thread - so the new state is computed here and [writeOnto] applies it inside the async transaction.
   */
  private data class TargetState(
    val uniqueId: Long,
    val itemId: Long,
    val durability: Int,
    val maxDurability: Int,
    val slots: Int,
    val upgradeLevel: Int,

    /** This copy's level, before the upgrade level is added to it. */
    val itemLevel: Int,
    val baseLevel: Int,

    /** Fixed and rolled together: what a new socket's level is computed with. */
    val stats: List<StatValue>
  ) {
    /**
     * What a crafter has to be able to reach to touch this particular copy.
     *
     * Kept as the arithmetic `Item.effectiveLevel` states rather than calling it, because this side of the
     * craft works off the live inventory mirror and never holds the template row.
     */
    val effectiveLevel: Int
      get() {
        return itemLevel + upgradeLevel
      }

    /** A socket is worth points, so cutting one raises the item level. */
    fun withSlots(slots: Int): TargetState {
      return copy(slots = slots, itemLevel = ItemLevel.of(baseLevel, stats, slots))
    }

    fun writeOnto(instance: ItemInstance) {
      instance.durability = durability
      instance.slots = slots
      instance.upgradeLevel = upgradeLevel
      instance.itemLevel = itemLevel
    }
  }

  companion object {
    /**
     * How far an upgrade can be pushed.
     *
     * The docs give Upgrade Equipment no cap at all, and unbounded is not a design - every equip script scales
     * off the level, so a hundred successful upgrades would be a hundred times the stat. Ten is the number
     * every other per-level table in the tree tops out at.
     */
    const val MAX_UPGRADE_LEVEL = 10

    /** The skill id that picks no skill when the crafting window opens. */
    const val NO_SKILL = 0L

    /** How many crafts may follow the first in one batch, so one request cannot keep a crafter busy for days. */
    const val MAX_REPEATS = 99

    private val LOG = KotlinLogging.logger { }
  }
}
