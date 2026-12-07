package net.bestia.zone.worldevent.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/** A seal a ritual reinforced, which cannot crack again before [restsUntil]. */
@Entity
@Table(name = "event_seal_rest")
class SealRest(
  @Id
  @Column(name = "subject_id", nullable = false)
  var subjectId: Long = 0,

  @Column(name = "rests_until", nullable = false)
  var restsUntil: Instant = Instant.EPOCH,
)
