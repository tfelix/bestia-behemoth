package net.bestia.zone.item.net

import net.bestia.zone.item.profession.Professions
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.item.ItemProvenance
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.skill.NoviceGate
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.modify
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.EquipmentChanges
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component
import net.bestia.zone.item.equip.EquipmentService
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.equip.SlotLock
import net.bestia.zone.item.equip.ThrowingHands
import net.bestia.zone.item.equip.toOpError
import net.bestia.zone.skill.SkillId
import net.bestia.zone.util.EntityId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.skill.ecs.KnownSkills

/**
 * Wears an item the player already holds. The server is the authority throughout: it resolves the
 * acting entity from the session (never from the message), asks [EquipmentService] for permission,
 * and on refusal re-pushes the untouched [Equipment] component so a client that already moved the
 * icon locally snaps back instead of silently drifting out of sync.
 *
 * Equipping over an occupied slot swaps: the old item goes back to being a plain inventory item,
 * matching what players expect from Ragnarok Online.
 */
@Component
class EquipItemHandler(
  private val itemTemplates: ItemTemplateRegistry,
  private val equipmentService: EquipmentService,
  private val equipmentChanges: EquipmentChanges,
  private val noviceGate: NoviceGate,
  private val connectionInfoService: ConnectionInfoService,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val outMessageProcessor: OutMessageProcessor,
  private val deadActionGuard: DeadActionGuard,
  private val itemStats: ItemStatCatalog,
  private val skillIds: SkillIds,
  private val throwingHands: ThrowingHands,
  private val worldView: WorldView,
) : TickMessageHandler<EquipItemCMSG> {
  override val wire = decoder(MessageCase.EQUIP_ITEM) { accountId, envelope ->
    EquipItemCMSG.fromBnet(accountId, envelope.equipItem)
  }

  override fun handle(world: World, msg: EquipItemCMSG): Boolean {
    val activeEntityId = connectionInfoService.getActiveEntityId(msg.playerId)
    if (deadActionGuard.refuses(world, activeEntityId, "equip an item")) {
      return true
    }

    val applied = world.modify(activeEntityId) { id ->
      val equipment = get(id, Equipment::class)
      val inventory = get(id, Inventory::class)

      if (equipment == null || inventory == null) {
        LOG.warn { "Entity $activeEntityId has no Equipment/Inventory component but tried to equip" }
        return@modify null
      }

      val held = inventory.byPlayerItemId(msg.playerItemId)?.takeUnless { equipment.isWorn(it.uniqueId) }
      val item = held?.let { itemTemplates.templateOf(it.itemId) }
      if (held == null || item == null) {
        equipment.markDirty()
        return@modify Applied(denial = EquipmentService.Denial.ITEM_NOT_FOUND)
      }

      val itemLevel = held.itemLevel.takeIf { it > 0 } ?: itemStats.itemLevelOf(item.id)
      val denial = equipmentService.checkEquip(
        equipment = equipment,
        inventory = inventory,
        item = item,
        slot = msg.slot,
        heldUniqueId = held.uniqueId,
        // Zero for an entity with no Level component at all, which the service reads as unqualified rather
        // than as exempt.
        wearerLevel = get(id, Level::class)?.level ?: 0,
        wearerIsNovice = noviceGate.isNovice(this, id),
        lockedSlots = SlotLock.lockedSlots(get(id, StatusEffects::class)),
        allowance = get(id, Professions::class)?.allowance,
        canDualWield = skillIds[SkillId.M_DUAL_WIELD]?.let { get(id, KnownSkills::class)?.knowsSkill(it, 1) } == true,
      )

      if (denial != null) {
        // Force a re-send of the unchanged authoritative state - this is what keeps the client in
        // sync after it optimistically rendered the item into the slot.
        equipment.markDirty()
        return@modify Applied(denial = denial)
      }

      val previous = equipmentChanges.takeOff(equipment, inventory, msg.slot)
      val worn = equipmentChanges.putOn(equipment, inventory, msg.slot, held, itemLevel)

      if (worn == null) {
        // Should be unreachable after checkEquip; restore whatever was there and refuse.
        previous?.let { equipmentChanges.restore(equipment, inventory, msg.slot, it) }
        equipment.markDirty()
        return@modify Applied(denial = EquipmentService.Denial.NOT_ALLOWED)
      }

      // An armed hand does not throw: the thrown ammo leaves the quiver and stays in the bag.
      val quiver = equipment.getQuiver()
        .takeIf { throwingHands.arms(item.id, msg.slot) && throwingHands.throws(it) }
        ?.filterNot(throwingHands::isThrown)
        ?.also { equipment.setQuiver(it) }

      // Gear feeds StatusValueRecalcSystem, so the derived values have to be rebuilt next tick.
      add(id, IsStatusValueDirty)

      Applied(
        itemId = item.id,
        uniqueId = worn.uniqueId,
        replacedUniqueId = previous?.uniqueId,
        fromPile = held.isStackable,
        provenance = worn.provenance,
        quiver = quiver,
      )
    }

    if (applied == null) {
      sendDenial(msg.playerId, EquipmentService.Denial.ITEM_NOT_FOUND)
      return true
    }

    if (applied.denial != null) {
      LOG.debug { "Account ${msg.playerId} may not equip item ${msg.playerItemId} in ${msg.slot}: ${applied.denial}" }
      sendDenial(msg.playerId, applied.denial)
      return true
    }

    schedulePersist(activeEntityId, msg, applied)

    return true
  }

  /** Write-behind of the durable equipped flag, off the tick thread (same shape as UseItemHandler). */
  private fun schedulePersist(wearerId: EntityId, msg: EquipItemCMSG, applied: Applied) {
    val masterId = connectionInfoService.getMasterId(msg.playerId)
    val playerBestiaId = connectionInfoService.getActivePlayerBestiaId(msg.playerId)

    asyncJobExecutor.submit(key = masterId) {
      // Unconditional: ItemContainer.equip refuses an occupied slot, and clearing an already empty
      // slot is a no-op, so this covers the swap case without a second branch.
      inventoryService.unequip(masterId, playerBestiaId, msg.slot)
      val isSaved = if (applied.fromPile) {
        inventoryService.equipFromPile(masterId, playerBestiaId, applied.itemId, applied.provenance, applied.uniqueId, msg.slot)
      } else {
        inventoryService.equip(masterId, playerBestiaId, applied.itemId, applied.uniqueId, msg.slot)
      }
      applied.quiver?.let { inventoryService.setQuiver(masterId, playerBestiaId, it) }
      if (!isSaved) takeOffAgain(wearerId, msg.slot, applied)
    }
  }

  /** The item was sold or sent while the player put it on, so the database no longer lets them wear it. */
  private fun takeOffAgain(wearerId: EntityId, slot: EquipmentSlot, applied: Applied) {
    LOG.warn { "Entity $wearerId may not wear item ${applied.itemId} (uniqueId ${applied.uniqueId}) in the database" }
    worldView.modify(wearerId) { id ->
      val equipment = get(id, Equipment::class) ?: return@modify
      if (equipment.get(slot)?.uniqueId != applied.uniqueId) return@modify

      equipmentChanges.takeOff(equipment, get(id, Inventory::class), slot)
      add(id, IsStatusValueDirty)
    }
  }

  private fun sendDenial(playerId: Long, denial: EquipmentService.Denial) {
    outMessageProcessor.sendToPlayer(playerId, OperationErrorSMSG(denial.toOpError()))
  }

  private data class Applied(
    val itemId: Long = 0L,
    val uniqueId: Long = 0L,
    val replacedUniqueId: Long? = null,
    /** Worn as a copy split off a pile, see [EquipmentChanges.putOn]. */
    val fromPile: Boolean = false,
    val provenance: ItemProvenance? = null,
    /** The quiver without its thrown ammo, when putting this on emptied it of that. */
    val quiver: List<Long>? = null,
    val denial: EquipmentService.Denial? = null
  )

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
