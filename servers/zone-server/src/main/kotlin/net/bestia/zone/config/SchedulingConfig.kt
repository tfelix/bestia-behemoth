package net.bestia.zone.config

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler

@Configuration
class SchedulingConfig {

  /** Runs every `@Scheduled` job that names no other scheduler, which Spring finds by this bean's name. */
  @Bean
  fun taskScheduler(builder: ThreadPoolTaskSchedulerBuilder): ThreadPoolTaskScheduler {
    return builder.build()
  }

  /** For planners that survey the ground for seconds, so the short jobs do not wait for them. */
  @Bean(PLANNING)
  fun planningScheduler(builder: ThreadPoolTaskSchedulerBuilder): ThreadPoolTaskScheduler {
    return builder.threadNamePrefix("planning-").build()
  }

  /** For the rounds in which nodes tell each other what they simulate: ten a second, too many to wait for a query. */
  @Bean(CLUSTER_CLOCKS)
  fun clusterClockScheduler(builder: ThreadPoolTaskSchedulerBuilder): ThreadPoolTaskScheduler {
    return builder.threadNamePrefix("cluster-clock-").build()
  }

  companion object {
    const val PLANNING = "planningScheduler"
    const val CLUSTER_CLOCKS = "clusterClockScheduler"
  }
}
