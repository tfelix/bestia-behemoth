package net.bestia.zone.text

import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Component

/** One node writes the texts of a world. The others learn here that there are new ones to show. */
@Component
class WrittenTextNews(
  private val texts: WorldTexts,
  private val news: NodeNews,
  private val jobs: AsyncJobExecutor,
) : NewsListener<WrittenTextNews.Written> {

  data class Written(val count: Int)

  override val hears = Written::class

  fun tell(count: Int) {
    news.tell(Written(count))
  }

  override fun heard(news: Written) {
    // Reading which texts are written is SQL, which the tick may not do.
    jobs.submit(JOB_KEY) { texts.refreshWritten() }
  }

  private companion object {
    const val JOB_KEY = "written-texts"
  }
}
