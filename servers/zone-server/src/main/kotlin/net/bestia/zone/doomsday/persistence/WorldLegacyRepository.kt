package net.bestia.zone.doomsday.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant

interface WorldLegacyRepository : JpaRepository<WorldLegacy, Long> {

  fun findTopByEndedAtLessThanEqualOrderByEndedAtDesc(at: Instant): WorldLegacy?

  fun findTopByOrderByEndedAtDesc(): WorldLegacy?
}
