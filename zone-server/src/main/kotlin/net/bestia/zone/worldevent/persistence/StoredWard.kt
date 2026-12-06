package net.bestia.zone.worldevent.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

/** An Eternity ward pillar and the mana it soaked up, in motes. Its position is in voxels. */
@Entity
@Table(name = "order_ward")
class StoredWard(
  @Column(nullable = false)
  var x: Long = 0,

  @Column(nullable = false)
  var y: Long = 0,

  @Column(nullable = false)
  var z: Long = 0,

  /** The master who raised it. A master keeps one ward. */
  @Column(name = "owner_master_id", nullable = false)
  var ownerMasterId: Long = 0,

  @Column(name = "charge_motes", nullable = false)
  var chargeMotes: Double = 0.0,

  @Column(name = "capacity_motes", nullable = false)
  var capacityMotes: Double = 0.0,

  /** The Bestia second it filled up, or 0 while it still draws. A full ward breaks if nobody empties it. */
  @Column(name = "full_since_second", nullable = false)
  var fullSinceSecond: Long = 0,

  @Column(name = "world_shape_version", nullable = false)
  var worldShapeVersion: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,
) {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  var id: Long = 0

  val isFull: Boolean
    get() {
      return fullSinceSecond != 0L
    }
}
