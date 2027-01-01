package net.bestia.zone.artificer.harvester

import net.bestia.zone.ai.domain.bestia.DeviceTending
import net.bestia.zone.ai.domain.bestia.OpenDevice
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.PlayerStructureService
import net.bestia.zone.prop.device.DeviceBag
import net.bestia.zone.prop.device.DeviceStateSender
import net.bestia.zone.prop.device.DeviceView
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A bestia under TEND orders looking after its master's Mana Harvesters: it takes the crystals out into its bag, for
 * its haul to carry to the chest, and keeps the dust topped up from its job chest. It loads a harvester once it has
 * room for half a load, so the walk to the chest is worth it, and the owner is told what changed as if they had done
 * it themselves.
 */
@Component
class HarvesterTending(
  private val structures: PlayerStructureRegistry,
  private val harvesters: Harvesters,
  private val work: HarvesterWork,
  private val config: HarvesterConfig,
  private val bag: DeviceBag,
  private val harvesterDevice: HarvesterDevice,
  private val states: DeviceStateSender,
) : DeviceTending {

  override val reads: ComponentClassSet =
    setOf(OwnedBestia::class, Master::class, Inventory::class, CarryCapacity::class, Position::class, CreateItemsIntent::class)

  override val writes: ComponentClassSet = setOf(Inventory::class, CreateItemsIntent::class)

  override fun needingCareIn(world: World, bestiaId: EntityId, area: WorkArea, chest: Inventory?): List<OpenDevice> {
    val masterId = world.get(bestiaId, OwnedBestia::class)?.masterId ?: return emptyList()
    val at = world.get(bestiaId, Position::class)?.toVec3L() ?: return emptyList()

    return structures.ofOwner(masterId)
      .filter { it.kind == StaticEntityKind.MANA_HARVESTER && !it.isUnderConstruction }
      .filter { area.contains(it.position) }
      .mapNotNull { entry ->
        val harvester = harvesters.of(entry.id)
        val fetch = refillOf(world, bestiaId, harvester, chest)
        val hasOutput = harvester.trayAmount > 0
        val loads = fetch.isNotEmpty() || seedInBag(world, bestiaId, harvester) != null

        if (hasOutput || loads) OpenDevice(entry.id, entry.position, fetch, hasOutput) else null
      }
      .sortedBy { it.position.distance(at) }
  }

  override fun tend(world: World, bestiaId: EntityId, device: OpenDevice): Boolean {
    val entry = structures.of(device.structureId)?.takeIf { it.kind == StaticEntityKind.MANA_HARVESTER } ?: return false
    val at = world.get(bestiaId, Position::class)?.toVec3L() ?: return false
    if (at.distance(entry.position) > REACH) return false

    var harvester = work.advance(harvesters.of(entry.id), entry.position).first
    var moved = false

    // The crystals first, lowest tier first, as far as the bag carries them.
    val tray = LinkedHashMap(harvester.tray)
    for ((itemId, amount) in harvester.tray.entries.sortedBy { work.tierOf(it.key) }) {
      val fits = bag.fittingAmount(world, bestiaId, itemId, amount)
      if (fits <= 0) continue
      bag.give(world, bestiaId, listOf(DeviceView.Stack(itemId, fits)))
      if (fits == amount) tray.remove(itemId) else tray[itemId] = amount - fits
      moved = true
    }
    harvester = harvester.copy(tray = tray)

    // Then the dust it carries, as much as the input has room for.
    seedInBag(world, bestiaId, harvester)?.let { seed ->
      val loading = minOf(bag.count(world, bestiaId, seed), config.inputCapacity - harvester.seedAmount)
      if (loading > 0 && harvesterDevice.payDust(world, bestiaId, entry.id, seed, loading)) {
        harvester = harvester.copy(seedItemId = seed, seedAmount = harvester.seedAmount + loading)
        moved = true
      }
    }

    if (moved) {
      harvesters.put(harvester)
      work.advance(harvester, entry.position)
      states.send(entry, harvesterDevice.view(world, entry))
    }

    return moved
  }

  /**
   * What to fetch from the chest for [harvester]: its own kind of dust, or the first kind the chest holds when it is
   * empty, up to a full load less what the bag already carries. Nothing while it has less than half a load of room.
   */
  private fun refillOf(world: World, bestiaId: EntityId, harvester: Harvester, chest: Inventory?): Map<Long, Int> {
    val room = config.inputCapacity - harvester.seedAmount
    if (room < config.inputCapacity / 2 || chest == null) return emptyMap()

    val seed = harvester.seedItemId.takeIf { it != 0L }
      ?: work.seedIds.firstOrNull { held(chest, it) > 0 }
      ?: return emptyMap()
    val wanted = minOf(room - bag.count(world, bestiaId, seed), held(chest, seed))

    return if (wanted > 0) mapOf(seed to wanted) else emptyMap()
  }

  /** The dust in the bag that may go into [harvester] now: its own kind, or any kind while it holds none. */
  private fun seedInBag(world: World, bestiaId: EntityId, harvester: Harvester): Long? {
    if (harvester.seedAmount >= config.inputCapacity) return null

    val candidates = if (harvester.seedItemId != 0L) listOf(harvester.seedItemId) else work.seedIds
    return candidates.firstOrNull { bag.count(world, bestiaId, it) > 0 }
  }

  private fun held(inventory: Inventory, itemId: Long): Int =
    inventory.getItems().filter { it.itemId == itemId }.sumOf { it.amount }

  private companion object {
    /** As close as its master must stand to work it, and a tile for the harvester's own footprint. */
    const val REACH = PlayerStructureService.RANGE_TILES + 1
  }
}
