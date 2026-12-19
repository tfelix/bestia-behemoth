package net.bestia.zone.text.persistence

import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import java.time.Instant
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.QueryHints
import org.springframework.data.repository.query.Param
import org.springframework.data.jpa.repository.JpaRepository

interface WorldTextRepository : JpaRepository<WorldText, WorldText.Key> {

  fun findAllBySubject(subject: String): List<WorldText>

  fun findAllByIdLocaleAndState(locale: String, state: WorldText.State): List<WorldText>

  fun findFirstByIdLocaleAndStateOrderByPriorityAscSubjectAsc(locale: String, state: WorldText.State): WorldText?

  fun countByIdLocaleAndState(locale: String, state: WorldText.State): Long

  /**
   * The rows a node may write next, locked for the caller's transaction. A row another node is claiming in this
   * moment is skipped, not waited for, so two nodes never take the same text.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @QueryHints(QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
  @Query(
    "select t from WorldText t where t.id.locale = :locale and (t.state = :waiting or " +
      "(t.state = :writing and t.claimedAt < :staleBefore)) order by t.priority asc, t.subject asc"
  )
  fun claimable(
    @Param("locale") locale: String,
    @Param("waiting") waiting: WorldText.State,
    @Param("writing") writing: WorldText.State,
    @Param("staleBefore") staleBefore: Instant,
    page: Pageable,
  ): List<WorldText>

  @Modifying
  @Query("update WorldText t set t.state = :waiting, t.claimedBy = null, t.claimedAt = null where t.state = :writing and t.claimedBy = :nodeId")
  fun letGoOf(@Param("nodeId") nodeId: Int, @Param("waiting") waiting: WorldText.State, @Param("writing") writing: WorldText.State): Int

  companion object {
    /** Hibernate's `LockOptions.SKIP_LOCKED`. */
    const val SKIP_LOCKED = "-2"
  }
}
