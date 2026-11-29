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

/** A master who did a deed for its Order in a Covenant week. The quota counts these as the active members. */
@Entity
@Table(
  name = "faction_week_member",
  uniqueConstraints = [UniqueConstraint(columnNames = ["week", "master_id"])],
)
class WeekMember(
  @Column(nullable = false)
  val week: Int,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  val faction: Faction,

  @Column(name = "master_id", nullable = false)
  val masterId: Long,
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0
}
