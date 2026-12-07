package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

/**
 * A deed a master did for a temple's request [questId], which its priest counts once the master reports it. Each
 * deed counts once per request: the same den hunted twice is one deed.
 */
@Entity
@Table(
  name = "temple_deed",
  uniqueConstraints = [UniqueConstraint(columnNames = ["master_id", "quest_id", "kind", "subject"])],
)
class TempleDeed(
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0,

  @Column(name = "master_id", nullable = false)
  var masterId: Long = 0,

  @Column(name = "quest_id", nullable = false)
  var questId: Long = 0,

  @Enumerated(EnumType.STRING)
  @Column(name = "kind", nullable = false, length = 16)
  var kind: Kind = Kind.HUNT,

  /** What the deed was about: for a hunt, the den's feature id. */
  @Column(name = "subject", nullable = false)
  var subject: Long = 0,

  @Column(name = "counted", nullable = false)
  var counted: Boolean = false,
) {

  enum class Kind {
    /** A pack near the town hunted. */
    HUNT,
  }
}
