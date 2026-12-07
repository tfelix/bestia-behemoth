package net.bestia.zone.worldevent.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface SealRestRepository : JpaRepository<SealRest, Long> {
  fun findAllByRestsUntilAfter(now: Instant): List<SealRest>
}
