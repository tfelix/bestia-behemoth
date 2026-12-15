package net.bestia.zone.item.repair

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId

/**
 * Using a repair kit restores the full durability of one held or worn item of its kind, wherever its owner stands.
 * Unlike a repair at the forge it never fails, which is what the higher price pays for.
 */
class RepairKitScript(
  private val kit: RepairKit,
  private val templates: ItemTemplateRegistry,
  private val mender: GearMender,
) : ItemScript {

  override val itemId: Long = kit.itemId

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    val inventory = world.get(userId, Inventory::class) ?: return false
    val target = args.long(ScriptArgKeys.TARGET_ITEM)?.let(inventory::byPlayerItemId) ?: return false

    // The window offers only the items that pass, so a refusal here is a stale or forged request.
    if (!accepts(world, userId, target)) {
      LOG.debug { "Entity $userId cannot use the $kit repair kit on item ${target.uniqueId}" }
      return false
    }

    mender.mend(world, userId, target)

    return true
  }

  private fun accepts(world: World, userId: EntityId, target: Inventory.Item): Boolean {
    val template = templates.templateOf(target.itemId) ?: return false

    return kit.mends(template) && mender.needsMending(world, userId, target)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
