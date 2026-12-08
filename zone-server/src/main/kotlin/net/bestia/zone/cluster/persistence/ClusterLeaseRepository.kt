package net.bestia.zone.cluster.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ClusterLeaseRepository : JpaRepository<ClusterLease, String> {

  @Modifying
  @Query(
    nativeQuery = true,
    value = "insert into cluster_lease (name, node_id, incarnation, epoch, expires_at) " +
      "values (:name, :nodeId, :incarnation, 1, timestampadd(second, :seconds, current_timestamp))"
  )
  fun insertHeld(
    @Param("name") name: String,
    @Param("nodeId") nodeId: Int,
    @Param("incarnation") incarnation: Long,
    @Param("seconds") seconds: Long,
  ): Int

  /**
   * Renews the caller's own lease, or takes one that ran out or belongs to an earlier start of the same node,
   * which is dead by then.
   *
   * `epoch` is set first on purpose: MariaDB lets a later assignment read what an earlier one wrote, and the
   * epoch must be judged by the holder the row had.
   */
  @Modifying
  @Query(
    nativeQuery = true,
    value = "update cluster_lease set " +
      "epoch = epoch + case when node_id = :nodeId and incarnation = :incarnation then 0 else 1 end, " +
      "node_id = :nodeId, incarnation = :incarnation, " +
      "expires_at = timestampadd(second, :seconds, current_timestamp) " +
      "where name = :name and ((node_id = :nodeId and incarnation <= :incarnation) or expires_at < current_timestamp)"
  )
  fun renewOrTake(
    @Param("name") name: String,
    @Param("nodeId") nodeId: Int,
    @Param("incarnation") incarnation: Long,
    @Param("seconds") seconds: Long,
  ): Int

  @Modifying
  @Query(
    nativeQuery = true,
    value = "update cluster_lease set expires_at = current_timestamp " +
      "where name = :name and node_id = :nodeId and incarnation = :incarnation"
  )
  fun giveUp(
    @Param("name") name: String,
    @Param("nodeId") nodeId: Int,
    @Param("incarnation") incarnation: Long,
  ): Int

  @Query("select l.epoch from ClusterLease l where l.name = :name")
  fun epochOf(@Param("name") name: String): Long?
}
