package net.bestia.zone.pantheon.persistence

import net.bestia.zone.pantheon.BlessingTheme
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface TempleFavourRepository : JpaRepository<TempleFavour, Long> {
  fun findByMasterIdAndTheme(masterId: Long, theme: BlessingTheme): TempleFavour?
  fun findAllByMasterIdAndLastsUntilAfter(masterId: Long, now: Instant): List<TempleFavour>
  fun deleteAllByLastsUntilBefore(now: Instant)
}
