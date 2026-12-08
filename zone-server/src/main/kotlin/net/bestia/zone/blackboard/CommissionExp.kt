package net.bestia.zone.blackboard

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.blackboard.persistence.CommissionExpRecord
import net.bestia.zone.blackboard.persistence.CommissionExpRecordRepository
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.workexp.ExpPayout
import net.bestia.zone.workexp.FightingTimeExp
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import kotlin.math.roundToInt

/**
 * The EXP commissions pay: half of what the same time spent fighting would, worn down when a master does many in a
 * day. See "Weariness" on the questing page of the design docs. Issuers never decide it, so nobody mints EXP.
 */
@Service
class CommissionExp(
  private val records: CommissionExpRecordRepository,
  private val payout: ExpPayout,
  private val statusEffects: StatusEffectService,
  private val masters: MasterEntityResolver,
  private val bestias: BestiaEntities,
  private val world: WorldView,
  private val config: BlackboardConfig,
  private val fightingTime: FightingTimeExp = FightingTimeExp(),
  private val clock: Clock = Clock.systemUTC(),
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  /** What a commission at danger level [cdl] that takes [effortSeconds] is worth before weariness. */
  fun estimate(cdl: Int, effortSeconds: Double): Int {
    if (effortSeconds < config.expTrivialSeconds) {
      return 0
    }

    return (config.expShare * fightingTime.expFor(cdl, effortSeconds, config.expMaxLevelShare)).roundToInt()
  }

  /**
   * Pays [exp] for work on quest [questId] to whoever did it - the master, or its bestia [workerBestiaId] - worn down
   * by the commissions the master was paid for before. One commission counts once for weariness, however many
   * hand-ins it takes. A worker not in the world is paid nothing.
   */
  @Transactional
  fun pay(masterId: Long, questId: Long, exp: Int, workerBestiaId: Long? = null) {
    if (exp <= 0) {
      return
    }
    // The bestia that did the work earns it; weariness is its master's all the same.
    val masterEntityId = masters.playedMasterEntityOf(masterId)
    val earner = if (workerBestiaId != null) bestias.liveEntityOf(workerBestiaId) else masterEntityId
    if (earner == null) {
      LOG.info { "The worker of commission $questId for master $masterId is not in the world, so its EXP is not paid" }
      return
    }

    val now = clock.instant()
    val counted = records.findAllByMasterIdAndPaidAtAfterOrderByPaidAt(masterId, now.minus(config.wearinessWindow))
    val record = records.findByMasterIdAndQuestId(masterId, questId)
      ?: records.save(CommissionExpRecord(masterId, questId, now, factorAfter(counted.size)))
    val window = if (record in counted) counted else counted + record
    val paid = (exp * record.factor).roundToInt()
    val wearsOffIn = Duration.between(now, window.first().paidAt.plus(config.wearinessWindow))

    afterCommit {
      world.post {
        payout.pay(this, earner, paid)
        val master = masterEntityId ?: return@post
        statusEffects.removeEffect(this, master, StatusEffectId.COMMISSION_WEARINESS.id, RemovalReason.CANCELLED)
        statusEffects.applyEffect(
          this, master, StatusEffectId.COMMISSION_WEARINESS, level = window.size,
          durationSeconds = wearsOffIn.toSeconds().toDouble(),
        )
      }
    }
  }

  private fun factorAfter(earlier: Int): Double {
    return config.weariness.getOrElse(earlier) { config.weariness.last() }
  }

  @Scheduled(fixedDelay = 60 * 60 * 1000L)
  @Transactional
  fun forgetWornOff() {
    if (!leases.holds(JobLeases.HOUSEKEEPING)) return

    records.deleteAllByPaidAtBefore(clock.instant().minus(config.wearinessWindow))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
