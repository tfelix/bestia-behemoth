package net.bestia.zone.item.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * How much of one orebody has been dug out. A deposit id only names the same body in the same world, so the row
 * carries both versions, as `PersistedChunkEdit` does.
 */
@Entity
@Table(name = "ore_deposit")
class PersistedOreDeposit(
  @Id
  @Column(name = "deposit_id", nullable = false)
  var depositId: Long = 0,

  @Column(nullable = false)
  var mined: Long = 0,

  /** Null until the background count has run. */
  @Column(name = "total_voxels")
  var total: Long? = null,

  @Column(name = "world_shape_version", nullable = false)
  var worldShapeVersion: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,
)
