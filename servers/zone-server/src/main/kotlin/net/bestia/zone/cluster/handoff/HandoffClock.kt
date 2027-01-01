package net.bestia.zone.cluster.handoff

import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.ecs.core.World
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Looks for entities on another node's ground a few times a second, between two ticks. */
@Component
class HandoffClock(
  private val handoff: EntityHandoff,
  private val world: World,
) {

  @Scheduled(fixedDelay = ROUND_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun round() {
    world.post { handoff.round(this) }
  }

  private companion object {
    /** How long an entity is simulated by the node it walked away from. */
    const val ROUND_MILLIS = 100L
  }
}
