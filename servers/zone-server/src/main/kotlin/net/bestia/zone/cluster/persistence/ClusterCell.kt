package net.bestia.zone.cluster.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

/**
 * Who simulates one cell of the world. See [net.bestia.zone.cluster.CellOwnerStore.CellRow].
 *
 * Cell 0 exists, and Spring Data takes an id of 0 for a row that is not saved yet: its `save` and `delete` do
 * the wrong thing for that cell. Change and delete rows by query.
 */
@Entity
@Table(name = "cluster_cell")
class ClusterCell(
  @Id
  val cell: Int,

  @Column(name = "node_id", nullable = false)
  var nodeId: Int,

  @Column(nullable = false)
  var epoch: Long,

  @Column(name = "move_group", nullable = false)
  var moveGroup: Int,
)
