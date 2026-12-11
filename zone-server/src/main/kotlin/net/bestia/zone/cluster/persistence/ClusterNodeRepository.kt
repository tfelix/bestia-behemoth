package net.bestia.zone.cluster.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant

interface ClusterNodeRepository : JpaRepository<ClusterNode, Int> {

  fun findByStoppedFalse(): List<ClusterNode>

  @Modifying
  @Query(
    "update ClusterNode n set n.incarnation = n.incarnation + 1, n.beat = 0, n.stopped = false, " +
      "n.publicEndpoint = :endpoint, n.linkEndpoint = :linkEndpoint, n.simulatesWorld = :simulatesWorld, " +
      "n.heartbeatAt = :now " +
      "where n.nodeId = :nodeId and n.incarnation = :incarnation and n.beat = :beat and n.stopped = :stopped"
  )
  fun takeOver(
    @Param("nodeId") nodeId: Int,
    @Param("incarnation") incarnation: Long,
    @Param("beat") beat: Long,
    @Param("stopped") stopped: Boolean,
    @Param("endpoint") endpoint: String,
    @Param("linkEndpoint") linkEndpoint: String?,
    @Param("simulatesWorld") simulatesWorld: Boolean,
    @Param("now") now: Instant,
  ): Int

  @Modifying
  @Query(
    "update ClusterNode n set n.beat = n.beat + 1, n.heartbeatAt = :now " +
      "where n.nodeId = :nodeId and n.incarnation = :incarnation"
  )
  fun beat(@Param("nodeId") nodeId: Int, @Param("incarnation") incarnation: Long, @Param("now") now: Instant): Int

  @Modifying
  @Query("update ClusterNode n set n.stopped = true where n.nodeId = :nodeId and n.incarnation = :incarnation")
  fun markStopped(@Param("nodeId") nodeId: Int, @Param("incarnation") incarnation: Long): Int
}
