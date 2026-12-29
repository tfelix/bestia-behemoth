package net.bestia.loadtest.play

import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.protocol.ShopOfferSmsgProto.ShopEntry
import net.bestia.protocol.ShopOfferSmsgProto.ShopOfferSMSG
import net.bestia.protocol.ShopQuoteCmsgProto.ShopQuoteCMSG
import net.bestia.protocol.ShopTradeCmsgProto.ShopLine
import net.bestia.protocol.ShopTradeCmsgProto.ShopTradeCMSG
import net.bestia.protocol.Vec3OuterClass.Vec3
import java.util.concurrent.ThreadLocalRandom

/** Goes from merchant to merchant, buys and sells small baskets, and now and then changes the weapon in hand. */
class Shopping(
  private val avatar: Avatar,
  private val town: Vec3,
  private val fleet: FleetKnowledge,
  private val counters: ActivityCounters
) : Activity {

  override fun act() {
    val person = nextShopkeeper()
    if (person == null) {
      counters.count("shop: no merchant around")
      goBackToTown()
      return
    }
    if (!avatar.approach(person, SHOP_WITHIN)) {
      counters.count("shop: not reached")
      goBackToTown()
      return
    }
    val answer = avatar.interactWith(person, MessageCase.SHOP_OFFER, MessageCase.CONVERSATION) ?: return
    fleet.remember(person.id, isMerchant = answer.hasShopOffer())
    if (answer.hasShopOffer()) {
      counters.count("shop: windows opened")
      trade(answer.shopOffer)
    }
    changeWeapon()
  }

  /** Mostly somebody known to sell; sometimes somebody new, which is how the shops are found at all. */
  private fun nextShopkeeper(): SeenEntity? {
    val people = avatar.seen.near(avatar.tile, SIGHT) { it.isTalker }
    val merchants = people.filter { fleet.isMerchant(it.id) }
    val unknown = people.filter { fleet.isUnknown(it.id) }.take(CHOICE)
    val looksForNew = unknown.isNotEmpty() && ThreadLocalRandom.current().nextInt(100) < NEW_FACE_PERCENT
    return if (merchants.isEmpty() || looksForNew) unknown.randomOrNull() else merchants.random()
  }

  private fun trade(firstOffer: ShopOfferSMSG) {
    var offer = firstOffer
    repeat(ThreadLocalRandom.current().nextInt(1, MOST_TRADES + 1)) {
      Thread.sleep(ThreadLocalRandom.current().nextLong(BROWSING_MILLIS, 2 * BROWSING_MILLIS))
      val basket = basketFrom(offer)
      if (basket.isEmpty()) {
        counters.count("shop: nothing to trade")
        return
      }
      val quote = avatar.ask(MessageCase.SHOP_QUOTE_RESULT) {
        shopQuote = ShopQuoteCMSG.newBuilder().setMerchantEntityId(offer.merchantEntityId).addAllLines(basket).build()
      }?.shopQuoteResult ?: return
      if (quote.hasRefusal()) {
        counters.count("shop: quote refused ${quote.refusal}")
        return
      }
      // The zone answers a trade that went through with the shelves as they are now.
      val shelves = avatar.ask(MessageCase.SHOP_OFFER) {
        shopTrade = ShopTradeCMSG.newBuilder().setMerchantEntityId(offer.merchantEntityId).addAllLines(basket)
          .setExpectedBalance(quote.balance).build()
      } ?: return
      counters.count("shop: trades")
      offer = shelves.shopOffer
    }
  }

  private fun basketFrom(offer: ShopOfferSMSG): List<ShopLine> {
    val coins = avatar.amountOf(Items.GOLD_COIN)
    val affordable = offer.entriesList.filter { it.offered > 0 && it.buyPrice in 1..coins / SPEND_AT_MOST_ONE_IN }
    val sellable = offer.entriesList.filter { it.sellPrice > 0 && avatar.amountOf(it.itemId.toInt()) > 0 }
    val bought = affordable.randomOrNull()?.let { line(it, amountUpTo(it.offered), selling = false) }
    val sold = sellable.filter { it.itemId != bought?.itemId }.randomOrNull()
      ?.let { line(it, amountUpTo(avatar.amountOf(it.itemId.toInt())), selling = true) }
    return listOfNotNull(bought, sold)
  }

  private fun line(entry: ShopEntry, amount: Int, selling: Boolean): ShopLine {
    return ShopLine.newBuilder().setItemId(entry.itemId).setAmount(amount).setSelling(selling).build()
  }

  private fun amountUpTo(limit: Int): Int {
    return ThreadLocalRandom.current().nextInt(1, limit.coerceIn(1, MOST_UNITS) + 1)
  }

  private fun changeWeapon() {
    if (ThreadLocalRandom.current().nextInt(100) >= CHANGE_WEAPON_PERCENT) {
      return
    }
    val sword = avatar.held(Items.NOVICE_SWORD) ?: return
    if (sword.equipped) avatar.unequip(Items.RIGHT_HAND) else avatar.equip(sword, Items.RIGHT_HAND)
    counters.count("shop: weapon changes")
  }

  private fun goBackToTown() {
    avatar.strollAround(town, STROLL_RADIUS)
  }

  private companion object {
    const val SIGHT = 80.0
    const val CHOICE = 10
    const val NEW_FACE_PERCENT = 20
    const val STROLL_RADIUS = 30L

    /** The zone's reach is 10 m. */
    const val SHOP_WITHIN = 7
    const val MOST_TRADES = 3
    const val MOST_UNITS = 3
    const val SPEND_AT_MOST_ONE_IN = 10
    const val BROWSING_MILLIS = 1_500L
    const val CHANGE_WEAPON_PERCENT = 30
  }
}
