package net.bestia.zone.item.equip

import net.bestia.zone.item.profession.GearAllowance
import net.bestia.zone.item.profession.Professions
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.skill.NoviceGate
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.EquipmentChanges
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.skill.MasterSkillsChangedEvent
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.skill.persistence.findByIdentifier
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service

/**
 * Takes off whatever a master or one of their bestias is wearing but no longer qualifies for.
 *
 * Ragnarok Online's `pc_checkitem`: rather than letting each item subscribe to the events that might
 * invalidate it, the one rule - [EquipmentService.checkStillWearable] - is simply re-asked over the worn gear
 * whenever something that feeds it has moved. That is what makes a *declarative* restriction work. An item
 * does not have to know which of the many ways its wearer can change applies to it, and a new trigger (a
 * respec, a GM skill reset, a content edit) costs one call rather than an audit of every script.
 *
 * Invoked today from the skill investment that can end a novicehood, and once more for the master and each
 * of their bestias when the master enters the world, which is what catches gear that became illegal while
 * nobody was holding it.
 *
 * ### Why it is split into phases
 *
 * [WorldView.read] and [WorldView.modify] hold the world for the whole block, and resolving an item template
 * is a database round trip. Doing that inside either scope would make the tick wait on I/O. So the worn gear
 * is copied out as plain values first, judged outside, and only the removals go back in.
 */
@Service
class EquipmentRevalidationService(
  private val world: WorldView,
  private val itemRepository: ItemRepository,
  private val equipmentService: EquipmentService,
  private val equipmentChanges: EquipmentChanges,
  private val noviceGate: NoviceGate,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val outMessageProcessor: OutMessageProcessor,
  private val skills: SkillRepository,
) {

  private val dualWieldId: Long? by lazy { skills.findByIdentifier(SkillId.M_DUAL_WIELD)?.id }

  /**
   * A plain listener rather than a transactional one: [MasterSkillsChangedEvent] is already published after
   * its own transaction has committed and after the entity has been updated, so there is nothing left here
   * to wait for a commit on.
   */
  @EventListener
  fun handleMasterSkillsChanged(event: MasterSkillsChangedEvent) {
    revalidate(event.masterId, event.entityId)
  }

  /** [playerBestiaId] names the wearer's container when [entityId] is a bestia; null means the master's own. */
  fun revalidate(masterId: Long, entityId: EntityId, playerBestiaId: PlayerBestiaId? = null) {
    val wearer = readWearer(entityId) ?: return

    if (wearer.worn.isEmpty()) {
      return
    }

    val templates = itemRepository.findAllById(wearer.worn.map { it.itemId }.distinct())
      .associateBy { it.id }

    val refused = wearer.worn.mapNotNull { piece ->
      val template = templates[piece.itemId] ?: return@mapNotNull null
      val denial = equipmentService.checkStillWearable(
        template, wearer.level, wearer.isNovice, wearer.allowance, piece.slot, wearer.canDualWield
      )
        ?: return@mapNotNull null

      Refused(piece, denial)
    }

    if (refused.isEmpty()) {
      return
    }

    val removed = stripOff(entityId, refused)
    if (removed.isEmpty()) {
      return
    }

    asyncJobExecutor.submit(key = masterId) {
      removed.forEach { inventoryService.unequip(masterId, playerBestiaId, slot = it.piece.slot) }
    }

    // One message per distinct reason, not per slot: losing the whole starter kit to one skill point is a
    // single thing that happened, and saying it three times would read as three failures.
    removed.map { it.denial }.distinct().forEach { denial ->
      outMessageProcessor.sendToPlayer(wearer.accountId, OperationErrorSMSG(denial.toOpError()))
    }

    LOG.debug { "Entity $entityId of master $masterId lost ${removed.size} worn item(s) on revalidation: ${removed.map { it.denial }}" }
  }

  private fun readWearer(entityId: EntityId): Wearer? {
    // Outside the scope: the first call reads the skill table, and no SQL may run on a world lease.
    val dualWield = dualWieldId

    return world.read {
      val equipment = get(entityId, Equipment::class) ?: return@read null
      val accountId = get(entityId, Account::class)?.accountId ?: return@read null

      Wearer(
        accountId = accountId,
        // Zero for an entity with no Level component, which checkStillWearable reads as unqualified rather
        // than as exempt - the same reading EquipItemHandler gives it.
        level = get(entityId, Level::class)?.level ?: 0,
        isNovice = noviceGate.isNovice(this, entityId),
        allowance = get(entityId, Professions::class)?.allowance,
        canDualWield = dualWield?.let { get(entityId, KnownSkills::class)?.knowsSkill(it, 1) } == true,
        worn = equipment.getWorn().map { (slot, item) -> WornPiece(slot, item.itemId, item.uniqueId, item.itemLevel) }
      )
    }
  }

  private fun stripOff(entityId: EntityId, refused: List<Refused>): List<Refused> {
    return world.modify(entityId) { id ->
      val equipment = get(id, Equipment::class) ?: return@modify emptyList()
      val inventory = get(id, Inventory::class)
      val removed = mutableListOf<Refused>()

      for (entry in refused) {
        val piece = entry.piece

        // The world was unlocked while the templates were fetched, so the player may have swapped this slot
        // in the meantime. Matching on the instance and not just the slot is what stops the sweep taking off
        // whatever happens to be there now.
        if (equipment.get(piece.slot)?.uniqueId != piece.uniqueId) {
          continue
        }

        equipmentChanges.takeOff(equipment, inventory, piece.slot) ?: continue
        removed.add(entry)
      }

      if (removed.isNotEmpty()) {
        add(id, IsStatusValueDirty)
      }

      removed
    } ?: emptyList()
  }

  /** What the rules need about the wearer, copied out of the world scope. */
  private data class Wearer(
    val accountId: Long,
    val level: Int,
    val isNovice: Boolean,
    /** Null for a bestia, which professions do not limit. */
    val allowance: GearAllowance?,
    val canDualWield: Boolean,
    val worn: List<WornPiece>
  )

  private data class WornPiece(val slot: EquipmentSlot, val itemId: Long, val uniqueId: Long, val itemLevel: Int)

  private data class Refused(val piece: WornPiece, val denial: EquipmentService.Denial)

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
