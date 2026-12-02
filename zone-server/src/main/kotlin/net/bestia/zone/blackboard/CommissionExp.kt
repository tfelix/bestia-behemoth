package net.bestia.zone.blackboard

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.blackboard.persistence.CommissionExpRecord
import net.bestia.zone.blackboard.persistence.CommissionExpRecordRepository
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
  private val world: WorldView,
  private val config: BlackboardConfig,
  private val fightingTime: FightingTimeExp = FightingTimeExp(),
  private val clock: Clock = Clock.systemUTC(),
) {

  /** What a commission at danger level [cdl] that takes [effortSeconds] is worth before weariness. */
  fun estimate(cdl: Int, effortSeconds: Double): Int {
    if (effortSeconds < config.expTrivialSeconds) {
      return 0
    }

    return (config.expShare * fightingTime.expFor(cdl, effortSeconds, config.expMaxLevelShare)).roundToInt()
  }

  /**
   * Pays [exp] for work on quest [questId] to a played master, worn down by the commissions it was paid for before.
   * One commission counts once for weariness, however many hand-ins it takes. A master nobody plays is paid nothing.
   */
  @Transactional
  fun pay(masterId: Long, questId: Long, exp: Int) {
    if (exp <= 0) {
      return
    }
    val masterEntityId = masters.playedMasterEntityOf(masterId)
    if (masterEntityId == null) {
      LOG.info { "Master $masterId is not played, so the EXP of commission $questId is not paid" }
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
        payout.pay(this, masterEntityId, paid)
        statusEffects.removeEffect(this, masterEntityId, StatusEffectId.COMMISSION_WEARINESS.id, RemovalReason.CANCELLED)
        statusEffects.applyEffect(
          this, masterEntityId, StatusEffectId.COMMISSION_WEARINESS, level = window.size,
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
    records.deleteAllByPaidAtBefore(clock.instant().minus(config.wearinessWindow))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
