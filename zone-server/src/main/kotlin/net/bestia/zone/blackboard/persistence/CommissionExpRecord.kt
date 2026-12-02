package net.bestia.zone.blackboard.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.Instant

/**
 * A commission that paid a master EXP, for weariness. The [factor] is fixed with the first payout, so the later
 * hand-ins of the same commission pay at the same rate.
 */
@Entity
@Table(name = "commission_exp_record", indexes = [Index(columnList = "master_id, paid_at")])
class CommissionExpRecord(
  @Column(name = "master_id", nullable = false)
  val masterId: Long,

  @Column(name = "quest_id", nullable = false)
  val questId: Long,

  @Column(name = "paid_at", nullable = false)
  val paidAt: Instant,

  @Column(nullable = false)
  val factor: Double,
) {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0
}
