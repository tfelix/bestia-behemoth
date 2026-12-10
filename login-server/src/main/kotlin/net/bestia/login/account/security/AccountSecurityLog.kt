package net.bestia.login.account.security

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.login.account.AccountConfig
import net.bestia.login.gamelogin.LoginClient
import org.springframework.data.domain.PageRequest
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/** The account's own record of what happened to it, shown on the security page. */
@Service
class AccountSecurityLog(
  private val events: AccountSecurityEventRepository,
  private val config: AccountConfig
) {

  @Transactional
  fun record(accountId: Long, type: SecurityEventType, credentialId: Long? = null, client: LoginClient? = null) {
    events.save(AccountSecurityEvent(accountId = accountId, type = type, credentialId = credentialId, client = client))
  }

  @Transactional(readOnly = true)
  fun recent(accountId: Long): List<AccountSecurityEvent> {
    return events.findByAccountIdOrderByCreatedAtDescIdDesc(accountId, PageRequest.of(0, RECENT_EVENTS))
  }

  @Scheduled(fixedDelayString = "PT6H")
  @Transactional
  fun prune() {
    val removed = events.deleteOlderThan(LocalDateTime.now().minusDays(config.securityEventRetentionDays))
    if (removed > 0) {
      LOG.debug { "Pruned $removed security events" }
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val RECENT_EVENTS = 50
  }
}
