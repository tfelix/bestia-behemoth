package net.bestia.login.recovery

import org.springframework.data.jpa.repository.JpaRepository
import java.time.LocalDateTime

interface AccountRecoveryRepository : JpaRepository<AccountRecovery, Long> {

  fun findByCredentialId(credentialId: Long): AccountRecovery?

  fun findAllByCompletesAtLessThanEqual(now: LocalDateTime): List<AccountRecovery>
}
