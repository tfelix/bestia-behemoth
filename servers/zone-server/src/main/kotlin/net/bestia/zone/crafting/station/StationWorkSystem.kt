package net.bestia.zone.crafting.station

import net.bestia.zone.prop.CollectPropIntentSystem
import net.bestia.zone.battle.ecs.status.LabourLedger
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.bestia.diary.BestiaHappened
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.crafting.CraftingService
import net.bestia.zone.crafting.Crafters
import net.bestia.zone.battle.ecs.exp.GainExp
import net.bestia.zone.battle.ecs.exp.GainExpSystem
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.workexp.WorkExpLedger
import net.bestia.zone.prop.station.WorkAssignment
import net.bestia.zone.crafting.Recipe
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.item.ecs.ObtainItemIntentSystem
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.CarryCheck
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.CampfireService
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.anchor.SimulationAnchor
import java.time.Clock
import org.springframework.stereotype.Component as SpringComponent

/**
 * Lets whoever has a [WorkAssignment] work through the queue of their station, one item at a time.
 *
 * That is one of the owner's bestias, which keeps working while its master is logged out, or else the owner while
 * they play. Each item rolls on its own and spends its share of the ingredients the station holds, made or failed.
 * A queue that cannot go on pauses and says why; it goes on by itself once the cause is gone.
 */
@SpringComponent
class StationWorkSystem(
  private val structures: PlayerStructureRegistry,
  private val recipes: RecipeRegistry,
  private val crafting: CraftingService,
  private val crafters: Crafters,
  private val profiles: CrafterProfiles,
  private val workers: StationWorkers,
  private val masterWorkplaces: MasterWorkplaces,
  private val itemTemplates: ItemTemplateRegistry,
  private val work: StationWork,
  private val states: StationStateSender,
  private val campfires: CampfireService,
  private val clock: Clock = Clock.systemUTC(),
  private val news: BestiaNews = BestiaNews { },
  private val labour: LabourLedger = LabourLedger(),
) : System {

  // In ITEMS rather than ACTIONS so every move of the tick is done before the range check, and before the grant
  // path so a finished item is in the bag the same tick. Before GainExpSystem so the work EXP of a finished item
  // is booked the same tick too.
  override val phase = Phase.ITEMS
  // Before a pick, as both tire a worker.
  override val before = setOf(ObtainItemIntentSystem::class, GainExpSystem::class, CollectPropIntentSystem::class)
  // Level and GuildMembership are read, and the ledger and GainExp written, when a finished item pays work EXP.
  override val reads: ComponentClassSet = setOf(
    Position::class, Inventory::class, CarryCapacity::class, Master::class, AiAgent::class, Level::class,
    GuildMembership::class,
  )
  override val writes: ComponentClassSet = setOf(
    ObtainItemIntent.CreateItemIntent::class, WorkAssignment::class, SimulationAnchor::class, WorkExpLedger::class,
    GainExp::class, StationWorking::class,
  )

  private var secondsUntilSettling = 0f

  override fun update(world: World, deltaTime: Float) {
    settleMasters(world, deltaTime)

    // Collected first: finishing an item changes components of the worker.
    val assignments = world.query(WorkAssignment::class).map { id -> id to get<WorkAssignment>().structureId }
    assignments.forEach { (workerId, structureId) ->
      workAt(world, workerId, structureId, deltaTime)
      showWork(world, workerId, structures.of(structureId))
    }

    val quit = world.query(StationWorking::class).map { id -> id }.filterNot { world.has(it, WorkAssignment::class) }
    quit.forEach { world.remove(it, StationWorking::class) }
  }

  /** Lets everybody in range see the worker busy, for as long as its queue really gets on. */
  private fun showWork(world: World, workerId: EntityId, station: StructureEntry?) {
    val shown = station?.takeIf { isGettingOn(world, workerId, it) }
      ?.let { StationWorking(StationMotion.of(it.kind), it.position) }
    val before = world.get(workerId, StationWorking::class)
    if (shown == before) return

    if (shown != null) world.add(workerId, shown) else world.remove(workerId, StationWorking::class)
  }

  private fun isGettingOn(world: World, workerId: EntityId, station: StructureEntry): Boolean {
    return station.queue.isNotEmpty() &&
        work.peek(station.id)?.pause == StationPause.NONE &&
        workers.workerOf(world, station) == workerId
  }

  private fun settleMasters(world: World, deltaTime: Float) {
    secondsUntilSettling -= deltaTime
    if (secondsUntilSettling > 0f) return

    secondsUntilSettling = SETTLE_MASTERS_EVERY_SECONDS
    masterWorkplaces.settle(world)
  }

  /** Shafts and breeding farms bind their bestias the same way, but have no queue. */
  private fun workAt(world: World, workerId: EntityId, structureId: Long, deltaTime: Float) {
    val station = structures.of(structureId) ?: return
    if (station.isUnderConstruction || workers.workerOf(world, station) != workerId) return

    if (station.queue.isNotEmpty()) {
      keepBurning(world, workerId, station)
      structures.of(structureId)?.let { advance(world, workerId, it, deltaTime) }
    } else if (station.takesAnyCrafter) {
      releaseCrafter(world, station)
    }
  }

  /** A bestia at a campfire with work feeds it from the chest next to it, as its master would. */
  private fun keepBurning(world: World, workerId: EntityId, station: StructureEntry) {
    if (station.kind != StaticEntityKind.CAMPFIRE || station.workerBestiaId == null) return

    if (workers.isInReach(world, workerId, station)) campfires.addWoodFromChest(world, station.id)
  }

  /** Tells a bestia worker its bag is in the way, so it carries its products to the chest. */
  private fun askToEmptyBag(world: World, workerId: EntityId) {
    val memory = world.get(workerId, AiAgent::class)?.memory ?: return
    memory.set(BestiaDomain.NO_ROOM_FOR_PRODUCT, true, BestiaDomain.NO_ROOM_FOR_PRODUCT.retain)
  }

  /** A free crafter whose station has nothing left to do moves on to another, or goes home. */
  private fun releaseCrafter(world: World, station: StructureEntry) {
    workers.unassign(world, station.id)
    structures.of(station.id)?.let { states.send(world, it) }
  }

  private fun advance(world: World, workerId: EntityId, station: StructureEntry, deltaTime: Float) {
    val progress = work.of(station.id)
    val entry = station.queue.first()
    val recipe = recipes.of(entry.recipeId)
    if (recipe == null) {
      LOG.warn { "Station ${station.id} queues recipe ${entry.recipeId}, which no longer exists; dropping it" }
      structures.setStationContents(station.id, station.queue.drop(1), station.held)
      return
    }

    val crafter = crafterOf(world, workerId, station)
    val pause = when {
      crafter == null -> StationPause.WORKER_OFFLINE
      !workers.isInReach(world, workerId, station) -> StationPause.WORKER_AWAY
      crafting.refusalToQueue(crafter, recipe) != null -> StationPause.CANNOT_CRAFT
      !station.canWorkAt(clock.instant()) -> StationPause.STATION_OUT
      !outputFits(world, workerId, recipe.output) -> StationPause.BAG_FULL
      else -> StationPause.NONE
    }
    if (pause != progress.pause) {
      progress.pause = pause
      tellStopped(station, pause)
    }
    if (pause != progress.toldPause) states.send(world, station)
    if (pause == StationPause.BAG_FULL) askToEmptyBag(world, workerId)
    if (pause != StationPause.NONE) return

    val craftSeconds = crafting.craftSecondsFor(crafter!!, recipe)
    progress.craftSeconds = craftSeconds
    progress.seconds += deltaTime
    if (progress.seconds < craftSeconds) return

    crafting.produceFromStation(world, workerId, crafter, recipe)

    val held = station.held.toMutableMap()
    recipe.inputTotals.forEach { (itemId, amount) -> held.merge(itemId, -amount, Int::plus) }
    val rest = station.queue.drop(1)
    val queue = if (entry.left == 1) rest else listOf(entry.copy(done = entry.done + 1)) + rest

    progress.seconds = 0f
    labour.record(workerId, craftSeconds)
    structures.setStationContents(station.id, queue, held)
    structures.of(station.id)?.let { states.send(world, it) }
    if (queue.isEmpty()) tell(station, BestiaHappened.Kind.QUEUE_FINISHED)
  }

  /** Only the pauses that last until somebody acts; a bag full or a worker off to eat sorts itself out. */
  private fun tellStopped(station: StructureEntry, pause: StationPause) {
    if (pause in StationPause.LASTING) tell(station, BestiaHappened.Kind.WORK_PAUSED, pause.name)
  }

  /** Told to the diary of the bestia that works [station]; the owner working it themself is there to see. */
  private fun tell(station: StructureEntry, kind: BestiaHappened.Kind, reason: String? = null) {
    val worker = station.workerBestiaId ?: return
    news.tell(BestiaHappened(this, station.ownerMasterId, worker, kind, place = station.kind.name, reason = reason))
  }

  /**
   * Skills and blueprints are always the master's. While the master plays they come from its entity, and are kept
   * for when it logs out; a bestia of an absent master crafts with the kept copy.
   */
  private fun crafterOf(world: World, workerId: EntityId, station: StructureEntry): Crafters.Crafter? {
    val masterEntityId = workers.playingOwnerOf(station)
      ?: return profiles.crafterFor(world, workerId, station.ownerMasterId)

    profiles.remember(world, masterEntityId)
    return crafters.of(world, workerId, masterEntityId)
  }

  private fun outputFits(world: World, workerId: EntityId, output: Recipe.ItemStack?): Boolean {
    if (output == null) return true

    val weight = itemTemplates.templateOf(output.itemId)?.weight ?: 0
    return CarryCheck.fits(world, workerId, weight * output.amount)
  }

  private companion object {
    /** How soon a master who walks up to a waiting station, or finishes another, starts on it. */
    const val SETTLE_MASTERS_EVERY_SECONDS = 1f

    val LOG = KotlinLogging.logger { }
  }
}
