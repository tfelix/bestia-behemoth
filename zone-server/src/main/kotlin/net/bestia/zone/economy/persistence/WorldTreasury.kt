package net.bestia.zone.economy.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * The NPC coin no town holds: the reserve's opening share, plus everything spent back into it.
 *
 * One row, unlike [SettlementLedger]. A settlement at its reference needs no row because its deviation is
 * zero; the reserve has no reference to be at, and a missing row would read as a world with no gold left
 * rather than one nobody has touched.
 *
 * Version stamped for [SettlementLedger]'s reason and one of its own: the reserve is only meaningful
 * against the settlement treasuries it was counted with, and a reseeded world has different ones.
 */
@Entity
@Table(name = "world_treasury")
class WorldTreasury(
  @Id
  @Column(name = "id", nullable = false)
  var id: Int = SINGLETON,

  @Column(nullable = false)
  var reserve: Double = 0.0,

  /** Coins' worth of gold minted out of the ground so far. */
  @Column(name = "gold_released", nullable = false)
  var goldReleased: Double = 0.0,

  /** The game-day the daily treasury pass last ran for; null before its first run. */
  @Column(name = "balanced_through_day", nullable = true)
  var balancedThroughDay: Double? = null,

  @Column(name = "world_shape_version", nullable = false)
  var worldShapeVersion: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,
) {
  /** Wall clock, for a human reading the table. Never read by code. */
  @Column(name = "updated_at", nullable = false)
  var updatedAt: Instant = Instant.now()

  companion object {
    const val SINGLETON = 1
  }
}
