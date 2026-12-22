package net.bestia.zone.account.persistence

import jakarta.persistence.LockModeType
import net.bestia.worldgen.core.Faction
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.findByIdOrNull
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import net.bestia.zone.account.MasterNotFoundException

@Repository
interface MasterRepository : JpaRepository<Master, Long> {
  fun findByName(name: String): Master?

  fun existsByIdAndAccountId(id: Long, accountId: Long): Boolean

  fun countByFaction(faction: Faction): Long

  fun findAllByAccountIdOrderBySlot(accountId: Long): List<Master>

  fun findAllByHomeSettlementName(homeSettlementName: String): List<Master>

  fun findAllByHomePostOffice(homePostOffice: Int): List<Master>

  @Query("select m.entityId from Master m where m.entityId in :entityIds")
  fun findEntityIdsIn(@Param("entityIds") entityIds: Collection<Long>): List<Long>

  /**
   * Same lookup as [findByIdOrNull], but takes a `SELECT ... FOR UPDATE` row lock for the rest of
   * the enclosing transaction. Use this instead of a plain find whenever the caller does a
   * read-modify-write against mutable master state (e.g. accumulating exp) that can be reached by
   * more than one concurrently-running job for the same master id - otherwise two such jobs can
   * each read the same starting value and one write clobbers the other (lost update).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select m from Master m where m.id = :id")
  fun findByIdForUpdate(@Param("id") id: Long): Master?

  /**
   * Gives every master at home in [from] the home [to] at ([x], [y], [z]), and returns how many moved.
   * One statement, so it takes the same row locks as [findByIdForUpdate] and cannot lose a write to it.
   */
  @Transactional
  @Modifying
  @Query(
    "update Master m set m.spawnPosition.x = :x, m.spawnPosition.y = :y, m.spawnPosition.z = :z, " +
      "m.homeSettlementName = :to where m.homeSettlementName = :from"
  )
  fun rehome(
    @Param("from") from: String,
    @Param("to") to: String,
    @Param("x") x: Long,
    @Param("y") y: Long,
    @Param("z") z: Long,
  ): Int

  @Query("select m from Master m where m.spawnPosition.x = :x and m.spawnPosition.y = :y and m.spawnPosition.z = :z")
  fun findAllSavedAt(@Param("x") x: Long, @Param("y") y: Long, @Param("z") z: Long): List<Master>
}

fun MasterRepository.findByIdOrThrow(id: Long): Master {
  return findByIdOrNull(id) ?: throw MasterNotFoundException()
}