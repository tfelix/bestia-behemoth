package net.bestia.zone.cluster.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface ClusterCellRepository : JpaRepository<ClusterCell, Int> {

  @Query("select c.cell from ClusterCell c")
  fun cells(): List<Int>

  @Query("select coalesce(sum(c.epoch), 0) from ClusterCell c")
  fun epochSum(): Long
}
