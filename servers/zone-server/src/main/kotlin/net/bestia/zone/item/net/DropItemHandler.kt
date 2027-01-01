package net.bestia.zone.item.net

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.retryingTransientFailures
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.DropSave
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import net.bestia.zone.util.EntityId
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.stereotype.Component
import kotlin.random.Random
import net.bestia.zone.ecs.core.WorldView
import java.time.Instant

/**
 * Drops an item to the ground. It leaves the live bag on the tick, so from then on nothing else can wear or spend
 * it, and lies on the ground once the database has moved it there. Only a failed transaction gives it back: when
 * the database does not hold it, the live bag showed too much, and it stays gone.
 */
@Component
class DropItemHandler(
  private val dropSave: DropSave,
  private val lootItemEntitySpawner: LootItemEntitySpawner,
  private val connectionInfoService: ConnectionInfoService,
  private val deadActionGuard: DeadActionGuard,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldView: WorldView,
  private val itemTemplates: ItemTemplateRegistry,
  private val outMessageProcessor: OutMessageProcessor,
  private val entityIds: EntityIdGenerator,
) : TickMessageHandler<DropItemCMSG> {
  override val wire = decoder(MessageCase.DROP_ITEM) { accountId, envelope ->
    DropItemCMSG.fromBnet(accountId, envelope.dropItem)
  }

  override fun handle(world: World, msg: DropItemCMSG): Boolean {
    if (msg.amount <= 0) {
      LOG.warn { "Invalid drop amount ${msg.amount} from player ${msg.playerId}" }
      return true
    }

    val activeEntityId = connectionInfoService.getActiveEntityId(msg.playerId)
    if (deadActionGuard.refuses(world, activeEntityId, "drop an item")) {
      return true
    }
    val masterId = connectionInfoService.getMasterId(msg.playerId)
    val playerBestiaId = connectionInfoService.getActivePlayerBestiaId(msg.playerId)

    val inventory = world.get(activeEntityId, Inventory::class)
    val held = inventory?.byPlayerItemId(msg.playerItemId)
    if (held == null || !mayDrop(held, world.get(activeEntityId, Equipment::class), msg.amount)) {
      LOG.warn { "Entity $activeEntityId does not hold ${msg.amount}x of item ${msg.playerItemId} to drop" }
      return true
    }
    if (itemTemplates.isBound(held.itemId)) {
      outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(OpError.ITEM_BOUND))
      return true
    }
    val stoodAt = world.get(activeEntityId, Position::class)?.toVec3L() ?: return true

    val taken = held.portion(msg.amount)
    inventory.take(msg.playerItemId, msg.amount)

    // Keyed by the master like every other write to its container.
    val dropped = lyingAt(besides(stoodAt), taken)
    asyncJobExecutor.submit(masterId) { dropDurably(masterId, playerBestiaId, activeEntityId, taken, dropped) }

    return true
  }

  private fun lyingAt(at: Vec3L, item: Inventory.Item): LootSnapshot {
    return LootSnapshot(
      entityId = entityIds.nextId(),
      itemId = item.itemId,
      amount = item.amount,
      uniqueId = item.uniqueId,
      x = at.x, y = at.y, z = at.z,
      provenance = item.provenance,
      // On the ground an endow can be dispelled, and its strength is still the endower's Potency.
      enchantments = item.enchantments.filterNot { it.hasEnded(Instant.now()) },
      itemLevel = item.itemLevel.takeIf { it > 0 },
    )
  }

  private fun besides(at: Vec3L): Vec3L {
    return Vec3L(at.x + Random.nextLong(-1, 2), at.y + Random.nextLong(-1, 2), at.z)
  }

  private fun dropDurably(
    masterId: Long,
    playerBestiaId: PlayerBestiaId?,
    fromEntityId: EntityId,
    taken: Inventory.Item,
    dropped: LootSnapshot,
  ) {
    val isSaved = try {
      retryingTransientFailures { dropSave.save(masterId, playerBestiaId, dropped) }
    } catch (e: Exception) {
      LOG.error(e) { "Dropping item ${taken.itemId} of master $masterId rolled back; entity $fromEntityId gets it back" }
      worldView.modify(fromEntityId) { id -> get(id, Inventory::class)?.addItem(taken) }
      return
    }

    if (!isSaved) {
      LOG.warn {
        "Entity $fromEntityId showed ${taken.amount}x item ${taken.itemId} (uniqueId ${taken.uniqueId}) its container " +
          "does not freely hold; nothing is dropped"
      }
      return
    }

    worldView.read {
      lootItemEntitySpawner.spawnLootItem(
        this,
        itemId = dropped.itemId,
        amount = dropped.amount,
        pos = Vec3L(dropped.x, dropped.y, dropped.z),
        uniqueId = dropped.uniqueId,
        entityId = dropped.entityId,
        provenance = dropped.provenance,
        itemLevel = dropped.itemLevel,
        enchantments = dropped.enchantments,
        isRehydrated = false,
      )
    }
  }

  /** Worn gear stays on until it is taken off. */
  private fun mayDrop(held: Inventory.Item, equipment: Equipment?, amount: Int): Boolean {
    val worn = held.equipped || equipment?.isWorn(held.uniqueId) == true

    return !worn && held.amount >= amount
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
