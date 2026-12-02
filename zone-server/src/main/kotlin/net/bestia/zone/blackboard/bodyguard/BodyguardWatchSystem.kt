package net.bestia.zone.blackboard.bodyguard

import net.bestia.zone.blackboard.BlackboardConfig
import net.bestia.zone.blackboard.BoardTowns
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.weather.EnvironmentalExposureSystem
import org.springframework.stereotype.Component as SpringComponent

/**
 * Watches every bodyguard job under way: the issuer arriving in its town with the guard close by completes it, the
 * issuer dying fails it. Only while the issuer is played; the outcome is written off the tick.
 */
@SpringComponent
class BodyguardWatchSystem(
  private val jobs: OpenBodyguards,
  private val commissions: BodyguardCommissions,
  private val masters: MasterEntityResolver,
  private val towns: BoardTowns,
  private val executor: AsyncJobExecutor,
  private val config: BlackboardConfig,
) : System {

  override val phase = Phase.UPKEEP

  /** The cold may kill an issuer on the road: that death is seen in the same tick. */
  override val after = setOf(EnvironmentalExposureSystem::class)
  override val schedule: Schedule = Schedule.EverySeconds(1f)
  override val reads: ComponentClassSet = setOf(Position::class, Dead::class)
  override val writes: ComponentClassSet = emptySet()

  /** Jobs already handed to the executor, so a slow write is not handed over twice. */
  private val settling = HashSet<Long>()

  override fun update(world: World, deltaTime: Float) {
    val running = jobs.running()
    settling.retainAll(running.map { it.questId }.toSet())

    for (job in running) {
      if (job.questId in settling) continue
      val issuer = masters.playedMasterEntityOf(job.issuerMasterId) ?: continue

      if (world.has(issuer, Dead::class)) {
        settle(job) { commissions.issuerDied(job.questId) }
      } else if (hasArrived(world, issuer, job)) {
        settle(job) { commissions.arrived(job.questId) }
      }
    }
  }

  private fun hasArrived(world: World, issuer: Long, job: OpenBodyguards.Job): Boolean {
    val issuerAt = world.get(issuer, Position::class)?.toVec3L() ?: return false
    if (towns.settlementAt(issuerAt) != job.destination) return false
    val guard = masters.playedMasterEntityOf(job.guardMasterId) ?: return false
    val guardAt = world.get(guard, Position::class)?.toVec3L() ?: return false

    return issuerAt.distance(guardAt) <= config.bodyguardReachMetres
  }

  private fun settle(job: OpenBodyguards.Job, outcome: () -> Unit) {
    settling += job.questId
    executor.submit(job.questId, outcome)
  }
}
