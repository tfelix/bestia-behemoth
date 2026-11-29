package net.bestia.zone.faction.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import net.bestia.worldgen.core.Faction
import net.bestia.zone.faction.covenant.CovenantResult

/** How one Order did in one Covenant week, written once the week is over. */
@Entity
@Table(
  name = "faction_covenant_week",
  uniqueConstraints = [UniqueConstraint(columnNames = ["week", "faction"])],
)
class CovenantWeekRecord(
  @Column(nullable = false)
  val week: Int,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  val faction: Faction,

  @Column(nullable = false)
  val score: Long,

  /** 0 in the Foothold, which sets no quota. */
  @Column(nullable = false)
  val quota: Long,

  @Column(name = "active_members", nullable = false)
  val activeMembers: Int,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  val result: CovenantResult,

  @Column(name = "advantage_points", nullable = false)
  val advantagePoints: Int,

  @Column(nullable = false)
  val leader: Boolean,
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0

  /** How far the Order got toward its quota; 0 without one. */
  val share: Double
    get() {
      return if (quota > 0) score.toDouble() / quota else 0.0
    }
}
