package net.bestia.zone.artificer.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import net.bestia.zone.artificer.harvester.Harvester
import java.time.Instant

/** A [Harvester] at rest, one row per Mana Harvester that was ever loaded. */
@Entity
@Table(name = "mana_harvester")
class HarvesterRow(
  @Id
  @Column(name = "structure_id")
  val structureId: Long,

  @Column(name = "harvester_rank", nullable = false) val rank: Int,
  @Column(name = "seed_item_id", nullable = false) val seedItemId: Long,
  @Column(name = "seed_amount", nullable = false) val seedAmount: Int,
  /** `itemId:amount` pairs joined by commas, in tray order. A handful of crystals does not earn a table. */
  @Column(name = "tray", nullable = false, length = 512) val tray: String,
  @Column(name = "job_seed_item_id", nullable = false) val jobSeedItemId: Long,
  @Column(name = "job_started_at") val jobStartedAt: Instant?,
  @Column(name = "job_due_at") val jobDueAt: Instant?,
) {

  fun toHarvester(): Harvester {
    return Harvester(
      structureId = structureId,
      rank = rank,
      seedItemId = seedItemId,
      seedAmount = seedAmount,
      tray = trayOf(tray),
      jobSeedItemId = jobSeedItemId,
      jobStartedAt = jobStartedAt,
      jobDueAt = jobDueAt,
    )
  }

  companion object {
    fun of(harvester: Harvester): HarvesterRow {
      return HarvesterRow(
        structureId = harvester.structureId,
        rank = harvester.rank,
        seedItemId = harvester.seedItemId,
        seedAmount = harvester.seedAmount,
        tray = harvester.tray.entries.joinToString(",") { (itemId, amount) -> "$itemId:$amount" },
        jobSeedItemId = harvester.jobSeedItemId,
        jobStartedAt = harvester.jobStartedAt,
        jobDueAt = harvester.jobDueAt,
      )
    }

    fun trayOf(text: String): Map<Long, Int> {
      val tray = LinkedHashMap<Long, Int>()
      text.split(',').filter { it.isNotBlank() }.forEach { pair ->
        val (itemId, amount) = pair.split(':')
        tray[itemId.toLong()] = amount.toInt()
      }
      return tray
    }
  }
}
