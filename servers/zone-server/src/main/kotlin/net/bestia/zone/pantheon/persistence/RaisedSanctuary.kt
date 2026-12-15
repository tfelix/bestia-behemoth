package net.bestia.zone.pantheon.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** The idol at the sanctuary [site] of a cult that was stamped out, which masters raised again. It stands for good. */
@Entity
@Table(name = "raised_sanctuary")
class RaisedSanctuary(
  @Id
  @Column(name = "site", nullable = false)
  var site: Int = 0,

  @Column(name = "raised_at", nullable = false)
  var raisedAt: Instant = Instant.EPOCH,
)
