package net.bestia.zone.wanderer.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

/** What a written character remembers of a master it talked to. */
@Entity
@Table(
  name = "wanderer_acquaintance",
  uniqueConstraints = [UniqueConstraint(columnNames = ["master_id", "character_id"])],
)
class Acquaintance(
  @Column(name = "master_id", nullable = false)
  var masterId: Long = 0,

  @Column(name = "character_id", nullable = false, length = 64)
  var characterId: String = "",

  @Column(name = "met_on_day", nullable = false)
  var metOnDay: Long = 0,

  /** The last Bestia day the master tried a riddle, right or wrong. */
  @Column(name = "tried_on_day")
  var triedOnDay: Long? = null,

  /** Ids of the riddles the master solved, comma separated. */
  @Column(nullable = false, length = 1024)
  var solved: String = "",
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0

  fun solvedRiddles(): Set<String> {
    return solved.split(',').filter { it.isNotEmpty() }.toSet()
  }

  fun solve(riddle: String) {
    solved = (solvedRiddles() + riddle).joinToString(",")
  }
}
