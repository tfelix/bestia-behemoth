package net.bestia.zone.wanderer

import net.bestia.zone.wanderer.persistence.AcquaintanceRepository
import net.bestia.zone.wanderer.persistence.StoredCompanyRepository
import net.bestia.zone.wanderer.persistence.StoredDateRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** A new world has every company back, the ones that lost a member too. */
@Component
class WandererWipe(
  private val companies: StoredCompanyRepository,
  private val dates: StoredDateRepository,
  private val acquaintances: AcquaintanceRepository,
) : WorldScopedData {

  override fun wipe() {
    companies.deleteAll()
    dates.deleteAll()
    acquaintances.deleteAll()
  }
}
