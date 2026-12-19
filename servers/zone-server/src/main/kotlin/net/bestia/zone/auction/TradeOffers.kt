package net.bestia.zone.auction

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Trade Agreements offered and not answered yet. An offer lapses after a minute. */
@Component
class TradeOffers(
  private val clock: Clock = Clock.systemUTC(),
  private val ids: EntityIdGenerator = SnowflakeEntityIdGenerator(),
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<TradeOffers.News> {

  /** An offer is answered on the node the other owner plays on, so every node keeps the open ones. */
  sealed class News {
    data class Offered(val offerId: Long, val offer: Offer) : News()

    data class Taken(val offerId: Long) : News()
  }

  override val hears = News::class

  override fun heard(news: News) {
    when (news) {
      is News.Offered -> offers[news.offerId] = news.offer
      is News.Taken -> offers.remove(news.offerId)
    }
  }


  /** [fromLevel] is the offerer's Trade Agreement level, which caps their partners. */
  data class Offer(
    val from: TradeLinks.Partner,
    val fromAccountId: Long,
    val toMasterId: Long,
    val fromLevel: Int,
    val expiresAt: Instant,
  )

  private val offers = ConcurrentHashMap<Long, Offer>()

  fun offer(from: TradeLinks.Partner, fromAccountId: Long, toMasterId: Long, fromLevel: Int): Long {
    val id = ids.nextId()
    val offer = Offer(from, fromAccountId, toMasterId, fromLevel, clock.instant().plus(LIFETIME))
    offers[id] = offer
    news?.tell(News.Offered(id, offer))

    return id
  }

  /** The offer [offerId] made to [masterId], removed; null when there is none or it lapsed. */
  fun take(offerId: Long, masterId: Long): Offer? {
    val offer = offers[offerId]?.takeIf { it.toMasterId == masterId } ?: return null
    offers.remove(offerId)
    news?.tell(News.Taken(offerId))
    return offer.takeIf { it.expiresAt.isAfter(clock.instant()) }
  }

  private companion object {
    val LIFETIME: Duration = Duration.ofMinutes(1)
  }
}
