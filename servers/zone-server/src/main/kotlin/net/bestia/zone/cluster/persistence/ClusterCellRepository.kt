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
  @Query("update ClusterCell c set c.nodeId = :to, c.epoch = c.epoch + 1 where c.cell in :cells and c.nodeId = :from")
  fun give(@Param("cells") cells: Collection<Int>, @Param("from") from: Int, @Param("to") to: Int): Int

  @Modifying
  @Query("update ClusterCell c set c.moveGroup = :moveGroup where c.cell = :cell")
  fun setMoveGroup(@Param("cell") cell: Int, @Param("moveGroup") moveGroup: Int): Int
}
