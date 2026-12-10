package net.bestia.login.account.security

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface AccountSecurityEventRepository : JpaRepository<AccountSecurityEvent, Long> {

  fun findByAccountIdOrderByCreatedAtDescIdDesc(accountId: Long, page: Pageable): List<AccountSecurityEvent>

  @Modifying
  @Query("DELETE FROM AccountSecurityEvent e WHERE e.createdAt < :cutoff")
  fun deleteOlderThan(@Param("cutoff") cutoff: LocalDateTime): Int
}
