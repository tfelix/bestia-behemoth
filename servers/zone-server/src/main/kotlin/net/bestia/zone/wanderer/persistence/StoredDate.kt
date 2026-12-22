package net.bestia.zone.wanderer.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** A date a game master set: this company, in that town, at that time. Deleted once it is over. */
@Entity
@Table(name = "wandering_date")
class StoredDate(
  @Column(name = "company_id", nullable = false, length = 64)
  var companyId: String = "",

  @Column(nullable = false)
  var settlement: Int = 0,

  /** The agenda entry it follows there. */
  @Column(name = "stop_index", nullable = false)
  var stopIndex: Int = 0,

  @Column(name = "starts_at_second", nullable = false)
  var startsAtSecond: Long = 0,

  @Column(name = "ends_at_second", nullable = false)
  var endsAtSecond: Long = 0,

  /** Whether the townsfolk were told. They are only in the last days before it. */
  @Column(nullable = false)
  var announced: Boolean = false,
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0
}
