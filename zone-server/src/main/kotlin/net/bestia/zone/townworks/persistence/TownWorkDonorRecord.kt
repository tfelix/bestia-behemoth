package net.bestia.zone.townworks.persistence

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import net.bestia.zone.townworks.TownWork
import java.io.Serializable
import java.time.Instant

/** What one master gave to one work in total: the plaque and the honor are counted from it. */
@Entity
@Table(name = "town_work_donor")
class TownWorkDonorRecord(
  @EmbeddedId
  var id: Key = Key(),

  /** As the master was called at the last donation, for the plaque. */
  @Column(name = "master_name", nullable = false, length = 64)
  var masterName: String = "",

  @Column(nullable = false)
  var coins: Long = 0,

  /** Breaks a tie on the plaque: whoever gave first. */
  @Column(name = "first_given_at", nullable = false)
  var firstGivenAt: Instant = Instant.EPOCH,

  @Column(name = "world_shape_version", nullable = false)
  var worldShapeVersion: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,
) {

  @Embeddable
  data class Key(
    @Column(nullable = false)
    var settlement: Int = 0,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    var work: TownWork = TownWork.POST_OFFICE_UPGRADE,

    /** No foreign key: masters live in a slice above this one. */
    @Column(name = "master_id", nullable = false)
    var masterId: Long = 0,
  ) : Serializable
}
