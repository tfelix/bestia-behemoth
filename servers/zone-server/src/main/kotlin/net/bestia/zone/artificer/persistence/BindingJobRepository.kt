package net.bestia.zone.artificer.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
interface BindingJobRepository : JpaRepository<BindingJob, Long> {

  fun findAllByStructureId(structureId: Long): List<BindingJob>

  fun existsByStructureId(structureId: Long): Boolean

  fun findAllByEndsAtLessThanEqual(at: Instant): List<BindingJob>
}
