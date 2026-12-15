package net.bestia.zone.artificer.altar

import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/** Rolls every Altar binding whose time is up, each on the job key of its Magic Artisan. */
@Component
class BindingJobResolver(
  private val bindings: BindingJobs,
  private val asyncJobs: AsyncJobExecutor,
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  /** Due bindings handed on and not yet rolled, so a slow queue does not get the same one twice. */
  private val queued = ConcurrentHashMap.newKeySet<Long>()

  @Scheduled(fixedDelay = 5_000L)
  fun resolveDue() {
    if (!leases.holds(JobLeases.DUE_DATES)) return

    for ((jobId, artisanMasterId) in bindings.due()) {
      if (!queued.add(jobId)) continue

      asyncJobs.submit(artisanMasterId) {
        try {
          bindings.resolve(jobId)
        } finally {
          queued.remove(jobId)
        }
      }
    }
  }
}
