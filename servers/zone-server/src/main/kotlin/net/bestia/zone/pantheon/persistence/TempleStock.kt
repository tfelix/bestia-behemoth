package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/** A temple's stock of its god's favoured good, as it was on Bestia day [asOfDay]. It has been used up since. */
@Entity
@Table(name = "temple_stock")
class TempleStock(
  @Id
  @Column(name = "settlement", nullable = false)
  var settlement: Int = 0,

  @Column(name = "units", nullable = false)
  var units: Int = 0,

  @Column(name = "as_of_day", nullable = false)
  var asOfDay: Long = 0,
)
