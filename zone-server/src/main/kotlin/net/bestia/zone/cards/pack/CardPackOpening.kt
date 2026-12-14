package net.bestia.zone.cards.pack

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.item.ecs.CarryCheck
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Puts the cards of an opened pack in the bag of whoever opened it. The cards arrive as fresh copies, so each one
 * remembers who found it, where and when.
 */
@Component
class CardPackOpening(
  private val packs: CardPacks,
  private val items: ItemTemplateRegistry,
  private val out: OutMessageProcessor,
) {

  /** False, and the pack stays sealed, when its cards do not fit in the bag that holds it. */
  fun open(world: World, userId: EntityId, packItemId: Long, rulesIds: List<Int>): Boolean {
    val grants = rulesIds.groupingBy { it }.eachCount().map { (card, copies) ->
      CreateItemIntent(checkNotNull(packs.itemIdOf(card)) { "No item carries card $card" }, copies)
    }
    // The pack is still in the bag here, and it leaves the bag as its cards arrive.
    val addedWeight = grants.sumOf { items.weightOf(it.itemId)!! * it.amount } - items.weightOf(packItemId)!!
    if (!CarryCheck.fits(world, userId, addedWeight)) {
      world.get(userId, Account::class)?.let { out.sendToPlayer(it.accountId, OperationErrorSMSG(OpError.CARD_PACK_TOO_HEAVY)) }
      return false
    }

    // Added to whatever the entity is already due this tick, because a second intent would replace the first.
    val due = world.get(userId, CreateItemsIntent::class)?.grants.orEmpty()
    world.add(userId, CreateItemsIntent(due + grants))

    return true
  }
}
