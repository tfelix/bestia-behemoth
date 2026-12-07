package net.bestia.zone.postal.office.upgrade

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.PropFootprint
import net.bestia.zone.prop.StructureEntry
import net.bestia.zone.settlement.TownLevel
import net.bestia.zone.settlement.TownLevels
import net.bestia.zone.settlement.TownRegistry
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service

/**
 * Raising a player town's post office a level: anybody in the town pays in materials and gold, and once all is in,
 * works on it, as a repair goes. See the office levels on the postal page of the design docs. Tick thread only.
 */
@Service
class OfficeUpgradeService(
  private val structures: PlayerStructureRegistry,
  private val towns: TownRegistry,
  private val levels: TownLevels,
  private val templates: ItemTemplateRegistry,
  private val inventoryService: InventoryService,
  private val reserve: WorldReserve,
  private val worldView: WorldView,
  private val worldService: WorldService,
  private val jobs: AsyncJobExecutor,
) {

  /** The next step as the post office window shows it. */
  data class Progress(
    val toLevel: Int,
    val materials: List<Material>,
    val workDoneSeconds: Float,
    val workSeconds: Float,
    val needs: TownLevel,
    val townIsReady: Boolean,
  )

  data class Material(val itemId: Long, val needed: Int, val held: Int)

  fun progressOf(structureId: Long): Progress? {
    val entry = structures.of(structureId) ?: return null
    val step = OfficeUpgrades.next(entry.upgrades) ?: return null
    val town = towns.standingAt(entry.position)

    return Progress(
      toLevel = step.toLevel,
      materials = materialsOf(step).map { (itemId, needed) -> Material(itemId, needed, entry.upgradeHeld[itemId] ?: 0) },
      workDoneSeconds = entry.upgradeWorkSeconds,
      workSeconds = step.workSeconds,
      needs = step.needs,
      townIsReady = town != null && levels.of(town) >= step.needs,
    )
  }

  /** Pays in what [actorId] carries toward the next level, and works on it once all is in; or stops working. */
  fun toggle(world: World, actorId: EntityId, officeEntityId: EntityId): OpError? {
    if (world.get(actorId, Upgrading::class)?.officeEntityId == officeEntityId) {
      world.remove(actorId, Upgrading::class)
      return null
    }

    val entry = officeOf(world, officeEntityId) ?: return OpError.REQUEST_REFUSED
    val step = OfficeUpgrades.next(entry.upgrades) ?: return OpError.OFFICE_MAX_LEVEL
    val town = towns.standingAt(entry.position) ?: return OpError.REPAIR_OUTSIDE_TOWN
    if (levels.of(town) < step.needs) return OpError.TOWN_LEVEL_TOO_LOW
    if (!isInReach(world, actorId, officeEntityId, entry)) return OpError.BUILD_OUT_OF_RANGE

    val held = payIn(world, actorId, entry, step)
    if (isPaid(held, step)) {
      world.add(actorId, Upgrading(officeEntityId))
      return null
    }

    return if (held == entry.upgradeHeld) OpError.REPAIR_NEEDS_MATERIALS else null
  }

  /** A finished player post office, or null. */
  fun officeOf(world: World, officeEntityId: EntityId): StructureEntry? {
    val structureId = world.get(officeEntityId, PlayerStructureIdentity::class)?.structureId ?: return null

    return structures.of(structureId)?.takeIf { it.kind == StaticEntityKind.POST_OFFICE && !it.isUnderConstruction }
  }

  /**
   * Whether [workerId] may go on working on [entry]: still in reach, the town still standing and big enough, and
   * the step paid for.
   */
  fun mayWork(world: World, workerId: EntityId, officeEntityId: EntityId, entry: StructureEntry): Boolean {
    val step = OfficeUpgrades.next(entry.upgrades) ?: return false
    val town = towns.standingAt(entry.position) ?: return false

    return levels.of(town) >= step.needs && isPaid(entry.upgradeHeld, step) &&
      isInReach(world, workerId, officeEntityId, entry)
  }

  /** Adds [seconds] of work; the office rises a level once the step's work is done. */
  fun work(entry: StructureEntry, seconds: Float, store: Boolean) {
    val step = OfficeUpgrades.next(entry.upgrades) ?: return
    val done = entry.upgradeWorkSeconds + seconds
    if (done < step.workSeconds) {
      structures.setUpgrade(entry.id, entry.upgrades, entry.upgradeHeld, done, store)
      return
    }

    structures.setUpgrade(entry.id, entry.upgrades + 1, emptyMap(), 0f)
    LOG.info { "Post office ${entry.id} rose to level ${step.toLevel}" }
  }

  private fun isInReach(world: World, actorId: EntityId, officeEntityId: EntityId, entry: StructureEntry): Boolean {
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return false
    val pose = world.get(officeEntityId, PropPose::class)
    val visual = world.get(officeEntityId, StaticVisual::class)
    val distance = if (pose != null && visual != null) {
      PropFootprint.distanceTo(actorAt, pose, visual, worldService.config.voxelSize)
    } else {
      actorAt.distance(entry.position).toDouble()
    }

    return distance <= PlayerStructureService.RANGE_TILES
  }

  private fun materialsOf(step: OfficeUpgrades.Step): Map<Long, Int> {
    return step.materials.mapNotNull { (name, amount) -> templates.idOf(name)?.let { it to amount } }.toMap()
  }

  private fun isPaid(held: Map<Long, Int>, step: OfficeUpgrades.Step): Boolean {
    return materialsOf(step).all { (itemId, needed) -> (held[itemId] ?: 0) >= needed }
  }

  /** Takes what the bag holds of what the step still lacks. @return what the office holds now */
  private fun payIn(world: World, actorId: EntityId, entry: StructureEntry, step: OfficeUpgrades.Step): Map<Long, Int> {
    val inventory = world.get(actorId, Inventory::class) ?: return entry.upgradeHeld
    val taken = materialsOf(step).mapValues { (itemId, needed) ->
      val missing = needed - (entry.upgradeHeld[itemId] ?: 0)
      val carried = inventory.getItems().filter { it.itemId == itemId && !it.equipped }.sumOf { it.amount }
      minOf(missing, carried).coerceAtLeast(0)
    }.filterValues { it > 0 }
    if (taken.isEmpty()) return entry.upgradeHeld

    take(world, actorId, inventory, taken)
    val held = (entry.upgradeHeld.keys + taken.keys).associateWith { (entry.upgradeHeld[it] ?: 0) + (taken[it] ?: 0) }
    structures.setUpgrade(entry.id, entry.upgrades, held, entry.upgradeWorkSeconds)

    return held
  }

  /** Off the live bag now, out of the database in a job; the gold goes back to the reserve once the database agrees. */
  private fun take(world: World, actorId: EntityId, inventory: Inventory, taken: Map<Long, Int>) {
    taken.forEach { (itemId, amount) -> inventory.takeAcrossPiles(itemId, amount) }
    val owner = ItemOwner.of(world, actorId) ?: return
    val coins = templates.idOf(OfficeUpgrades.COIN)?.let { taken[it] } ?: 0

    jobs.submit(key = owner.masterId) {
      if (!inventoryService.consumeAll(owner.masterId, taken.map { it.key to it.value }, owner.playerBestiaId)) {
        LOG.warn { "Master ${owner.masterId} paid $taken into a post office upgrade the database did not have" }
        return@submit
      }
      if (coins > 0) worldView.read { reserve.charge(-coins.toDouble(), CoinSource.OFFICE_UPGRADE) }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
