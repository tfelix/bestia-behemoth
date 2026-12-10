package net.bestia.zone.cards

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.cards.persistence.CardAlbum
import net.bestia.zone.cards.persistence.CardAlbumRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.LiveInventoryMirror
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

/**
 * Card albums: a master sorts cards from the bag into an album it carries and back out.
 *
 * The cards move into the album's own container as an auction listing's goods move into escrow, so each card is in
 * exactly one place at any time. An album gets its row the first time it is opened or filled, so neither the
 * dealer nor a craft needs to know about albums.
 */
@Service
class CardAlbums(
  private val world: WorldView,
  private val albums: CardAlbumRepository,
  private val inventoryService: InventoryService,
  private val itemTemplates: ItemTemplateRegistry,
  private val origins: CardOrigins,
  private val connections: ConnectionInfoService,
  private val transactions: TransactionTemplate,
  private val out: OutMessageProcessor,
  private val config: CardsConfig,
  private val liveBags: LiveInventoryMirror,
) {

  fun open(accountId: AccountId, albumId: Long) {
    if (!holdsAlbum(accountId, albumId)) return deny(accountId, OpError.REQUEST_REFUSED)

    sendContents(accountId, albumId)
  }

  fun put(accountId: AccountId, albumId: Long, cardIds: List<Long>) {
    val masterId = connections.getMasterId(accountId)
    val masterEntityId = connections.getSelectedMasterEntityId(accountId)
    val wanted = cardIds.distinct()

    val cards = world.read {
      val bag = get(masterEntityId, Inventory::class) ?: return@read null
      if (!holds(bag, albumId)) return@read null
      wanted.mapNotNull { bag.byPlayerItemId(it) }.filter { isCard(it) }
    }
    if (cards == null || cards.size != wanted.size) {
      LOG.warn { "Master $masterId sent an impossible album put: album $albumId, cards $cardIds" }
      return deny(accountId, OpError.REQUEST_REFUSED)
    }

    val outcome = transactions.execute { status ->
      val album = lockedAlbum(albumId)
      if (album.container.slots.size + cards.size > config.albumCapacity) return@execute PutOutcome.Full

      val moved = cards.map { card ->
        inventoryService.moveToEscrow(masterId, card.itemId, card.uniqueId, 1, album.container)
          ?: run {
            status.setRollbackOnly()
            return@execute PutOutcome.NotHeld
          }
      }
      PutOutcome.Moved(moved)
    }

    when (outcome) {
      is PutOutcome.Moved -> outcome.cards.forEach { liveBags.take(masterEntityId, it) }
      PutOutcome.Full -> return deny(accountId, OpError.CARD_ALBUM_FULL)
      PutOutcome.NotHeld, null -> return deny(accountId, OpError.REQUEST_REFUSED)
    }
    sendContents(accountId, albumId)
  }

  fun take(accountId: AccountId, albumId: Long, cardUniqueIds: List<Long>) {
    if (!holdsAlbum(accountId, albumId)) return deny(accountId, OpError.REQUEST_REFUSED)
    val masterId = connections.getMasterId(accountId)

    val arrived = transactions.execute {
      val album = albums.findLocked(albumId) ?: return@execute emptyList()
      cardUniqueIds.distinct().mapNotNull { inventoryService.moveOneFromEscrow(album.container, masterId, it) }
    }.orEmpty()

    liveBags.grant(connections.getSelectedMasterEntityId(accountId), arrived)
    sendContents(accountId, albumId)
  }

  private fun holdsAlbum(accountId: AccountId, albumId: Long): Boolean {
    val masterEntityId = connections.getSelectedMasterEntityId(accountId)

    return world.read { get(masterEntityId, Inventory::class)?.let { holds(it, albumId) } } == true
  }

  private fun holds(bag: Inventory, albumId: Long): Boolean {
    return bag.byPlayerItemId(albumId)?.itemId == ITEM_ID
  }

  private fun isCard(held: Inventory.Item): Boolean {
    return !held.equipped && itemTemplates.templateOf(held.itemId)?.cardSpecies != null
  }

  /** The album's row, made the first time it is used. */
  private fun lockedAlbum(albumId: Long): CardAlbum {
    return albums.findLocked(albumId) ?: albums.save(CardAlbum(albumId))
  }

  private fun sendContents(accountId: AccountId, albumId: Long) {
    val cards = transactions.execute {
      albums.findById(albumId).orElse(null)?.container?.slots.orEmpty().mapNotNull { slot ->
        val card = slot.itemInstance ?: return@mapNotNull null
        CardAlbumSMSG.Card(card.id, card.item.id, origins.of(card.id))
      }
    }.orEmpty()

    out.sendToPlayer(accountId, CardAlbumSMSG(albumId, config.albumCapacity, cards))
  }

  private fun deny(accountId: AccountId, code: OpError) {
    out.sendToPlayer(accountId, OperationErrorSMSG(code))
  }

  private sealed interface PutOutcome {
    data class Moved(val cards: List<ReservedItem>) : PutOutcome
    data object Full : PutOutcome
    data object NotHeld : PutOutcome
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** `card_album` in items.yml. */
    const val ITEM_ID = 952L
  }
}
