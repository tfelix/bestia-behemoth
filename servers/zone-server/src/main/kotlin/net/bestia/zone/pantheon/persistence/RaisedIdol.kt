package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** The idol of the ruined town [ruin], which masters raised again. It stands for good. */
@Entity
@Table(name = "raised_idol")
class RaisedIdol(
  @Id
  @Column(name = "ruin", nullable = false)
  var ruin: Int = 0,

  @Column(name = "raised_at", nullable = false)
  var raisedAt: Instant = Instant.EPOCH,
)
