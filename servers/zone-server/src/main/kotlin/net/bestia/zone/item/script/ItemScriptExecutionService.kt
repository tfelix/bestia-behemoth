package net.bestia.zone.item.script

import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.util.EntityId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.script.ScriptArgs
import org.springframework.stereotype.Service

@Service
class ItemScriptExecutionService(
  private val itemScripts: List<ItemScript>,
  private val sources: List<ItemScriptSource> = emptyList(),
) {

  /** Every script: the one-class-per-item ones and the catalogue ones. Lazy, as a source's item names resolve. */
  val allScripts: List<ItemScript> by lazy { itemScripts + sources.flatMap { it.scripts() } }

  private val itemScriptsById by lazy { allScripts.associateBy { it.itemId } }


  /** The script bound to [itemId], or null for an item that does nothing when used. */
  fun scriptOf(itemId: Long): ItemScript? = itemScriptsById[itemId]

  /**
   * Executes [itemScript] for the given user and, on success, consumes one from the held item [playerItemId]
   * names in the user's live ECS [Inventory]. Returns true if an item was consumed; the caller persists the
   * matching DB decrement.
   */
  fun use(world: World, userId: EntityId, itemScript: ItemScript, playerItemId: Long, args: ScriptArgs): Boolean {
    val uniqueId = world.get(userId, Inventory::class)?.byPlayerItemId(playerItemId)?.uniqueId ?: 0L
    val isSuccess = itemScript.executeHeld(world, userId, args, uniqueId)

    if (isSuccess) {
      val inventory = world.getOrThrow(userId, Inventory::class)
      inventory.take(playerItemId, 1)
    }

    return isSuccess
  }
}
