package net.bestia.zone.cluster.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ClusterCellRepository : JpaRepository<ClusterCell, Int> {

  @Query("select c.cell from ClusterCell c")
  fun cells(): List<Int>

  @Query("select coalesce(sum(c.epoch), 0) from ClusterCell c")
  fun epochSum(): Long

  @Modifying
  @Query("update ClusterCell c set c.moveGroup = :moveGroup where c.cell = :cell")
  fun setMoveGroup(@Param("cell") cell: Int, @Param("moveGroup") moveGroup: Int): Int
}
