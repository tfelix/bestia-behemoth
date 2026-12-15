package net.bestia.zone.cards.persistence

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface CardAlbumRepository : JpaRepository<CardAlbum, Long> {

  /** Locked, so two requests on one album are served one after the other and both see its true count. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT a FROM CardAlbum a WHERE a.itemInstanceId = :itemInstanceId")
  fun findLocked(itemInstanceId: Long): CardAlbum?
}
