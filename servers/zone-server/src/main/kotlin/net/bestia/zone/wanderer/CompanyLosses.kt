package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.wanderer.persistence.StoredDateRepository
import org.springframework.stereotype.Component

/** What the death of a member does: the company breaks up for good in this world, and people talk about it. */
@Component
class CompanyLosses(
  private val catalogue: WandererCatalogue,
  private val companies: Companies,
  private val dates: StoredDateRepository,
  private val news: WandererNews,
  private val jobs: AsyncJobExecutor,
) {

  /** [member] was killed at [at]. From the tick. */
  fun killed(companyId: String, member: String, at: GroundRoute.Point) {
    val company = catalogue.company(companyId) ?: return
    val lost = catalogue.character(member) ?: return
    val before = companies.stateOf(companyId)
    if (before?.phase == Phase.BROKEN_UP) return

    LOG.info { "$member was killed; the company $companyId breaks up" }
    companies.brokeUp(companyId, member, at)
    news.brokeUp(company, lost, at, before?.visited.orEmpty() + listOfNotNull(before?.settlement))

    jobs.submit(companyId) {
      companies.change(companyId) { stored ->
        stored.phase = Phase.BROKEN_UP
        stored.lostMember = member
        stored.x = at.x
        stored.y = at.y
        stored.route = ""
        true
      }
      dates.deleteAll(dates.findAllByCompanyIdOrderByStartsAtSecond(companyId))
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
