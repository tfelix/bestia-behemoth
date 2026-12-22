package net.bestia.zone.item.net

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.battle.ActionGuard
import net.bestia.zone.battle.ActionReactions
import net.bestia.zone.battle.status.ActionLock
import net.bestia.zone.battle.status.EntityAction
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.eating.EatingService
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.item.script.ItemScriptExecutionService
import net.bestia.zone.item.script.ItemScriptNotFoundException
import net.bestia.zone.message.IoMessageHandler
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.decoder
import net.bestia.zone.skill.NoviceGate
import net.bestia.zone.util.EntityId
import net.bestia.protocol.OperationErrorProto
import org.springframework.stereotype.Component
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.persistence.Item

@Component
class UseItemHandler(
  private val itemScriptExecutionService: ItemScriptExecutionService,
  private val itemTemplates: ItemTemplateRegistry,
  private val connectionInfoService: ConnectionInfoService,
  private val inventoryService: InventoryService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val deadActionGuard: DeadActionGuard,
  private val actionGuard: ActionGuard,
  private val noviceGate: NoviceGate,
  private val outMessageProcessor: OutMessageProcessor,
  private val world: WorldView,
  private val eatingService: EatingService,
  private val actionReactions: ActionReactions = ActionReactions.NONE,
) : IoMessageHandler<UseItemCMSG> {
  override val wire = decoder(MessageCase.USE_ITEM) { accountId, envelope ->
    UseItemCMSG.fromBnet(accountId, envelope.useItem)
  }

  /** What a click on an item comes to, judged in one look at the world. */
  private sealed interface Attempt {
    data object Refused : Attempt
    data object NoviceOnly : Attempt
    data object Eating : Attempt
    class Consumes(
      val itemId: Long,
      val playerItemId: Long,
      val uniqueId: Long,
      val provenance: ItemProvenance?,
      val script: ItemScript,
    ) : Attempt
  }

  override fun handle(msg: UseItemCMSG): Boolean {
    val activeEntityId = connectionInfoService.getActiveEntityId(msg.playerId)

    when (val attempt = world.modify(activeEntityId) { id -> judge(this, id, msg) }) {
      null, Attempt.Refused, Attempt.Eating -> Unit
      Attempt.NoviceOnly -> {
        outMessageProcessor.sendToPlayer(msg.playerId, OperationErrorSMSG(OperationErrorProto.OpError.ITEM_NOVICE_ONLY))
      }
      is Attempt.Consumes -> consume(activeEntityId, attempt, msg)
    }

    return true
  }

  /** Asked before the database gives the item up, so a refusal costs nothing and needs nothing given back. */
  private fun judge(world: World, entityId: EntityId, msg: UseItemCMSG): Attempt {
    if (deadActionGuard.refuses(world, entityId, "use an item") ||
      actionGuard.refuses(world, entityId, ActionLock.ITEM)
    ) {
      return Attempt.Refused
    }

    val held = world.get(entityId, Inventory::class)?.byPlayerItemId(msg.playerItemId)
    if (held == null) {
      LOG.warn { "Entity $entityId holds no item ${msg.playerItemId}" }
      return Attempt.Refused
    }

    val template = itemTemplates.templateOf(held.itemId)
    if (template == null) {
      LOG.warn { "Item ${held.itemId} is not in the catalogue" }
      return Attempt.Refused
    }

    if (template.type != Item.ItemType.USABLE) {
      LOG.warn { "Item ${template.id} was not usable but account ${msg.playerId} tried to use it" }
      return Attempt.Refused
    }

    if (template.noviceOnly && !noviceGate.isNovice(world, entityId)) {
      return Attempt.NoviceOnly
    }

    // A meal is eaten over a channel and only taken from the bag once it is through, see EatingService.
    if (eatingService.isMeal(template.id)) {
      eatingService.begin(world, entityId, held.playerItemId)
      return Attempt.Eating
    }

    val script = itemScriptExecutionService.scriptOf(template.id)
      ?: throw ItemScriptNotFoundException(itemTemplates.identifierOf(template.id) ?: template.id.toString())

    return Attempt.Consumes(template.id, held.playerItemId, held.uniqueId, held.provenance, script)
  }

  private fun consume(entityId: EntityId, item: Attempt.Consumes, msg: UseItemCMSG) {
    // Durable first and outside the world lock: an effect cannot be taken back, so it only happens once the
    // database has given the item up. Taking it from the live inventory alone let a copy the database no longer
    // held be used again and again.
    val masterId = connectionInfoService.getMasterId(msg.playerId)
    val playerBestiaId = connectionInfoService.getActivePlayerBestiaId(msg.playerId)
    val removed = inventoryService.removeNamedFromOwner(masterId, playerBestiaId, item.itemId, 1, item.uniqueId, item.provenance)
    if (removed == null) {
      LOG.warn { "Entity $entityId holds no item ${item.itemId} in the database, refusing to use it" }
      return
    }

    // `this` is the full World, valid only within this lock-held scope.
    val consumed = runCatching {
      world.modify(entityId) { id ->
        itemScriptExecutionService.use(this, id, item.script, item.playerItemId, msg.args).also { used ->
          if (used) actionReactions.notifyActed(this, id, EntityAction.USED_ITEM)
        }
      }
    }

    if (consumed.getOrNull() != true) {
      asyncJobExecutor.submit(key = masterId) {
        inventoryService.grantToOwner(masterId, playerBestiaId, item.itemId, 1, removed.uniqueId, provenance = item.provenance)
      }
    }
    consumed.getOrThrow()
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
