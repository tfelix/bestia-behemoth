package net.bestia.zone.account.persistence

import jakarta.persistence.LockModeType
import net.bestia.zone.util.PlayerBestiaId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.findByIdOrNull
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import net.bestia.zone.account.PlayerBestiaNotFoundException

@Repository
interface PlayerBestiaRepository : JpaRepository<PlayerBestia, Long> {

  fun findAllByMasterId(masterId: Long): List<PlayerBestia>

  fun findAllByMasterIdAndStoredAtIsNull(masterId: Long): List<PlayerBestia>

  fun findAllByStoredAtIsNull(): List<PlayerBestia>

  /** Every bestia that is out in the world, to choose the ones of an area before their rows are loaded. */
  @Query(
    "select new net.bestia.zone.account.persistence.PlayerBestiaPlace(b.id, b.position.x, b.position.y, b.position.z) " +
        "from PlayerBestia b where b.storedAt is null"
  )
  fun findPlacesInWorld(): List<PlayerBestiaPlace>

  fun findAllByOrderPresetId(orderPresetId: Long): List<PlayerBestia>

  fun findAllByDepositedAtStructureId(structureId: Long): List<PlayerBestia>

  fun findAllByEntityIdIsNull(): List<PlayerBestia>

  fun findAllBySexIsNull(): List<PlayerBestia>

  fun findByEntityId(entityId: Long): PlayerBestia?

  @Query("select b.entityId from PlayerBestia b where b.entityId in :entityIds")
  fun findEntityIdsIn(@Param("entityIds") entityIds: Collection<Long>): List<Long>

  /** Locks the row for a read-modify-write, like `MasterRepository.findByIdForUpdate`. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from PlayerBestia b where b.id = :id")
  fun findByIdForUpdate(@Param("id") id: PlayerBestiaId): PlayerBestia?
}

fun PlayerBestiaRepository.findByIdOrThrow(id: PlayerBestiaId): PlayerBestia {
  return findByIdOrNull(id) ?: throw PlayerBestiaNotFoundException(id)
}
