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
import net.bestia.zone.faction.deed.FactionDeed

/**
 * The points an Order earned with one kind of deed in one province during one Covenant week. The Covenant sums
 * them per Order, influence per province.
 */
@Entity
@Table(
  name = "faction_deed_tally",
  uniqueConstraints = [UniqueConstraint(columnNames = ["faction", "deed", "province_index", "week"])],
)
class DeedTally(
  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  val faction: Faction,

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 32)
  val deed: FactionDeed,

  @Column(name = "province_index", nullable = false)
  val provinceIndex: Int,

  @Column(nullable = false)
  val week: Int,

  @Column(nullable = false)
  var points: Long = 0,
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0
}
