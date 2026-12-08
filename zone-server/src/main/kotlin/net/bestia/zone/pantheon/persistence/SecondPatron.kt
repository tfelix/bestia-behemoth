package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** The forgotten god [deity] that the town [town] took into its temple, besides its own god. */
@Entity
@Table(name = "second_patron")
class SecondPatron(
  @Id
  @Column(name = "town", nullable = false)
  var town: Int = 0,

  @Column(name = "deity", nullable = false)
  var deity: Int = 0,

  @Column(name = "taken_in_at", nullable = false)
  var takenInAt: Instant = Instant.EPOCH,
)
