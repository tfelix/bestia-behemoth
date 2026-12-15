package net.bestia.zone.cards.pack

import net.bestia.zone.cards.CardDecks
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId

/**
 * Opening a starter deck: its sixty cards, and the same list saved as a deck, so a new player can challenge someone
 * at once without building a deck first.
 */
class StarterDeckScript(
  private val starter: CardPacks.Starter,
  private val opening: CardPackOpening,
  private val decks: CardDecks,
  private val asyncJobExecutor: AsyncJobExecutor,
) : ItemScript {

  override val itemId: Long = starter.itemId

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    val owner = ItemOwner.of(world, userId) ?: return false
    val accountId = world.get(userId, Account::class)?.accountId ?: return false
    val cards = starter.cards.flatMap { (card, copies) -> List(copies) { card } }
    if (!opening.open(world, userId, itemId, cards)) return false

    asyncJobExecutor.submit(key = owner.masterId) { decks.saveStarter(accountId, owner.masterId, starter.deckName, starter.cards) }

    return true
  }
}
