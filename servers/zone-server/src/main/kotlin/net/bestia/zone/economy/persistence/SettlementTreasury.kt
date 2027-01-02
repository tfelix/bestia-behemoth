package net.bestia.zone.economy.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import org.springframework.data.domain.Persistable

/**
 * What one town holds. Kept apart from [SettlementLedger] because a ledger row is deleted once the town is back
 * at its reference, and a treasury row never is: dropping one would create or destroy the coin in it.
 *
 * Version stamped for [SettlementLedger]'s reasons.
 */
@Entity
@Table(name = "settlement_treasury")
class SettlementTreasury(
  @Id
  @Column(name = "settlement", nullable = false)
  var settlement: Int = 0,

  @Column(nullable = false)
  var treasury: Double = 0.0,

  @Column(name = "world_shape_version", nullable = false)
  var worldShapeVersion: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,
) : Persistable<Int> {
  /** Wall clock, for a human reading the table. Never read by code. */
  @Column(name = "updated_at", nullable = false)
  var updatedAt: Instant = Instant.now()

  override fun getId(): Int {
    return settlement
  }

  /** Every save merges: Spring takes an id of 0, the first town's index, for a row that was never saved. */
  override fun isNew(): Boolean {
    return false
  }
}
