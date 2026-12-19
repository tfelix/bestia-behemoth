package net.bestia.zone.cluster.field

import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.world.HomesDryTeller
import net.bestia.zone.world.SpawnPointAvailability
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

/** Carries [SpawnPointAvailability.HomesDry] between the nodes. */
@Component
class HomesDryNews(
  private val news: NodeNews,
  @Lazy private val availability: SpawnPointAvailability,
) : HomesDryTeller, NewsListener<SpawnPointAvailability.HomesDry> {

  override val hears = SpawnPointAvailability.HomesDry::class

  override fun tell(homes: SpawnPointAvailability.HomesDry) {
    news.tell(homes)
  }

  override fun heard(news: SpawnPointAvailability.HomesDry) {
    availability.heard(news)
  }
}
