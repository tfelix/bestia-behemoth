package net.bestia.zone.recap.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Lob
import jakarta.persistence.Table
import org.hibernate.Length

/** The ground one master surveyed itself in this world, whatever became of the charts drawn from it. */
@Entity
@Table(name = "master_survey")
class MasterSurvey(
  @Id
  @Column(name = "master_id")
  val masterId: Long,

  /** `CoverageCodec`-encoded, as `MapChart.coverage` is. */
  @Lob
  @Column(name = "coverage", nullable = false, length = Length.LONG32)
  var coverage: ByteArray,
)
