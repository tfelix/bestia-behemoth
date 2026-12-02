package net.bestia.zone.postal.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

/** The coach's way between two towns, measured once. [edges] are the road edges it takes, comma separated. */
@Entity
@Table(name = "town_road", uniqueConstraints = [UniqueConstraint(columnNames = ["from_settlement", "to_settlement"])])
class TownRoad(
  @Column(name = "from_settlement", nullable = false)
  val fromSettlement: Int,

  @Column(name = "to_settlement", nullable = false)
  val toSettlement: Int,

  @Column(nullable = false)
  var km: Double,

  @Column(columnDefinition = "TEXT", nullable = false)
  var edges: String,
) {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0
}
