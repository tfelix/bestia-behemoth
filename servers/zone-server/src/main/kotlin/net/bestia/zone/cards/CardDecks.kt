package net.bestia.zone.cards

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.text.WordFilter
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.cards.match.CardRatings
import net.bestia.zone.cards.match.CardTableLoader
import net.bestia.zone.cards.persistence.CardAlbumRepository
import net.bestia.zone.cards.persistence.CardDeck
import net.bestia.zone.cards.persistence.CardDeckRepository
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.persistence.ContainerSlot
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.AccountId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

/**
 * The card decks a master builds and keeps on the zone. A deck may be saved as a draft that the rules do not allow
 * yet, so the master can build it over time. Every answer says which decks can be played: the rules allow them,
 * and the master owns every copy they name.
 *
 * A master owns the copies in the bag and in the card albums in the bag, unless they are worn or promised in a
 * trade. Ownership is only a hint here: a match checks it again when it starts and when it ends.
 */
@Service
class CardDecks(
  private val decks: CardDeckRepository,
  private val masters: MasterRepository,
  private val albums: CardAlbumRepository,
  private val itemTemplates: ItemTemplateRegistry,
  private val tables: CardTableLoader,
  private val ratings: CardRatings,
  private val connections: ConnectionInfoService,
  private val transactions: TransactionTemplate,
  private val out: OutMessageProcessor,
) {

  fun send(accountId: AccountId) {
    out.sendToPlayer(accountId, decksOf(connections.getMasterId(accountId)))
  }

  fun save(accountId: AccountId, deckId: Long?, name: String, cards: Map<Int, Int>) {
    val masterId = connections.getMasterId(accountId)
    val deckName = name.trim()
    // The deck builder only offers names and cards like these, so any other request is not from an honest client.
    if (!isSavable(deckName, cards)) {
      LOG.warn { "Master $masterId sent an impossible deck of ${cards.size} different cards" }
      return deny(accountId, OpError.REQUEST_REFUSED)
    }

    when (store(masterId, deckId, deckName, cards)) {
      SaveOutcome.SAVED -> send(accountId)
      SaveOutcome.LIMIT -> out.sendToPlayer(accountId, OperationErrorSMSG(OpError.CARD_DECK_LIMIT, listOf("$MAX_DECKS")))
      SaveOutcome.NOT_FOUND -> deny(accountId, OpError.REQUEST_REFUSED)
    }
  }

  /**
   * The deck of an opened starter. The cards arrive even when the master has no room for another deck. No list is
   * sent: this runs before the new cards are written, so it would call the deck not owned.
   */
  fun saveStarter(accountId: AccountId, masterId: Long, name: String, cards: Map<Int, Int>) {
    if (store(masterId, null, name, cards) == SaveOutcome.LIMIT) {
      out.sendToPlayer(accountId, OperationErrorSMSG(OpError.CARD_DECK_LIMIT, listOf("$MAX_DECKS")))
    }
  }

  private fun store(masterId: Long, deckId: Long?, name: String, cards: Map<Int, Int>): SaveOutcome {
    return transactions.execute {
      val deck = if (deckId == null) {
        if (decks.countByMasterId(masterId) >= MAX_DECKS) return@execute SaveOutcome.LIMIT
        CardDeck(masterId, name)
      } else {
        decks.findByIdAndMasterId(deckId, masterId) ?: return@execute SaveOutcome.NOT_FOUND
      }
      deck.name = name
      deck.cards.clear()
      deck.cards.putAll(cards)
      decks.save(deck)
      SaveOutcome.SAVED
    } ?: SaveOutcome.NOT_FOUND
  }

  fun delete(accountId: AccountId, deckId: Long) {
    val masterId = connections.getMasterId(accountId)
    val deleted = transactions.execute {
      val deck = decks.findByIdAndMasterId(deckId, masterId) ?: return@execute false
      decks.delete(deck)
      true
    }

    if (deleted != true) return deny(accountId, OpError.REQUEST_REFUSED)
    send(accountId)
  }

  /** The deck as the table deals it, or null if the master has no such deck or cannot play it now. */
  fun playable(masterId: Long, deckId: Long): List<Int>? {
    val deck = decksOf(masterId).decks.firstOrNull { it.id == deckId } ?: return null
    if (!deck.legal || !deck.owned) {
      return null
    }
    return deck.cards.flatMap { (card, copies) -> List(copies) { card } }
  }

  fun ownsAll(masterId: Long, cards: List<Int>): Boolean {
    val owned = transactions.execute { ownedCopies(masterId) }!!
    return cards.groupingBy { it }.eachCount().all { (card, copies) -> (owned[card] ?: 0) >= copies }
  }

  private fun isSavable(name: String, cards: Map<Int, Int>): Boolean {
    val cardIds = itemTemplates.all().mapNotNullTo(HashSet()) { it.cardRulesId }
    return name.isNotEmpty() && name.length <= CardDeck.NAME_LENGTH && name.none { it.isISOControl() } &&
      WordFilter.standard.allowsName(name) &&
      cards.all { (card, copies) -> card in cardIds && copies in 1..MAX_DECK_CARDS } &&
      cards.values.sumOf { it.toLong() } <= MAX_DECK_CARDS
  }

  private fun decksOf(masterId: Long): CardDecksSMSG {
    val (saved, owned) = transactions.execute {
      val saved = decks.findAllByMasterIdOrderById(masterId).map { Triple(it.id, it.name, it.cards.toMap()) }
      saved to ownedCopies(masterId)
    }!!
    val table = tables.table

    val views = saved.map { (id, name, cards) ->
      val problems = table?.deckProblems(cards.flatMap { (card, copies) -> List(copies) { card } }).orEmpty()
      CardDecksSMSG.Deck(
        id = id,
        name = name,
        cards = cards,
        legal = table != null && problems.isEmpty(),
        owned = cards.all { (card, copies) -> (owned[card] ?: 0) >= copies },
        problems = problems,
      )
    }

    return CardDecksSMSG(views, owned, MAX_DECKS, ratings.standing(masterId))
  }

  /** Free copies by rules card id, in the bag and in the albums in the bag. */
  private fun ownedCopies(masterId: Long): Map<Int, Int> {
    val bag = masters.findByIdOrNull(masterId)?.container?.slots.orEmpty().filter { it.isFree }
    val albumIds = bag.filter { it.template.id == CardAlbums.ITEM_ID }.mapNotNull { it.itemInstance?.id }
    val inAlbums = albums.findAllById(albumIds).flatMap { it.container.slots }.filter { it.isFree }

    return (bag + inAlbums)
      .mapNotNull { slot: ContainerSlot -> slot.template.cardRulesId?.let { card -> card to slot.amount } }
      .groupingBy { (card, _) -> card }
      .fold(0) { total, (_, amount) -> total + amount }
  }

  private fun deny(accountId: AccountId, code: OpError) {
    out.sendToPlayer(accountId, OperationErrorSMSG(code))
  }

  private enum class SaveOutcome { SAVED, LIMIT, NOT_FOUND }

  companion object {
    const val MAX_DECKS = 10

    /** Not a rule of the game, which has no largest deck: it bounds what one request can store. */
    const val MAX_DECK_CARDS = 200

    private val LOG = KotlinLogging.logger { }
  }
}
