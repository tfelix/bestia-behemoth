package net.bestia.zone.prop.chest

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.ChestStorage
import net.bestia.zone.item.ecs.SlotStorage
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.toLiveInventory
import net.bestia.zone.item.loot.PropertySpill
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.prop.persistence.PlayerStructureRepository
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * What every chest holds, live, whether its prop stands in the world or not. Chests are few, so all are loaded
 * at boot, and a chest's prop gets the same [Inventory] each time it spawns. Tick thread only, like
 * [PlayerStructureRegistry].
 */
@Service
class ChestStorages(
  private val structures: PlayerStructureRegistry,
  private val rows: PlayerStructureRepository,
  private val itemStats: ItemStatCatalog,
  private val propertySpill: PropertySpill,
) {

  private val contentsByStructureId = HashMap<Long, Inventory>()

  /** Boot-time only, before the tick loop starts, and inside a transaction: a container's slots are lazy. */
  fun load(chestStructureIds: Collection<Long>) {
    take(read(chestStructureIds))

    LOG.info { "Loaded the contents of ${contentsByStructureId.size} chest(s)" }
  }

  /** Off the tick and inside a transaction, as [load]. [take] the result on the tick. */
  fun read(chestStructureIds: Collection<Long>): Map<Long, Inventory> {
    return rows.findAllById(chestStructureIds)
      .mapNotNull { row -> row.storage?.let { row.id to it.toLiveInventory(itemStats) } }
      .toMap()
  }

  fun take(contents: Map<Long, Inventory>) {
    contentsByStructureId.putAll(contents)
  }

  /** Forgets the contents of a chest that stands on in another node's world. They are saved with its container. */
  fun forget(structureId: Long) {
    contentsByStructureId.remove(structureId)
  }

  /** Gives the prop [entityId] of the chest [structureId] its owner and its contents. */
  fun furnish(world: World, entityId: EntityId, structureId: Long) {
    val entry = structures.of(structureId) ?: return

    val chest = ChestStorage(structureId, entry.ownerMasterId, entry.ownerAccountId)
    world.add(entityId, chest)
    world.add(entityId, SlotStorage.ofChest(chest))
    world.add(entityId, contentsOf(structureId))
  }

  /** A chest placed after boot starts empty. */
  fun contentsOf(structureId: Long): Inventory {
    return contentsByStructureId.getOrPut(structureId) { Inventory(mutableListOf()) }
  }

  /**
   * Drops what a fallen chest held at [at], for anyone but [ownerAccountId] to steal. Its container goes with the
   * structure row; the copies it held live on as ground items. Posted, so the drops happen outside the system
   * that saw the chest fall.
   */
  fun spill(structureId: Long, ownerMasterId: Long, ownerAccountId: AccountId?, at: Vec3L) {
    val contents = contentsByStructureId.remove(structureId)?.getItems() ?: return

    propertySpill.drop(ownerMasterId, ownerAccountId, at, contents.map(PropertySpill.Pile::of))

    if (contents.isNotEmpty()) LOG.info { "Chest $structureId spilled ${contents.size} pile(s) at $at" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
