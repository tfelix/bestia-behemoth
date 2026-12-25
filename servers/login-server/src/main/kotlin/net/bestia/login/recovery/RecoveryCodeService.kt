package net.bestia.login.recovery

import net.bestia.login.util.SecureTokens
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/** One recovery code per account: a new one replaces the old. */
@Service
class RecoveryCodeService(
  private val recoveryCodes: RecoveryCodeRepository
) {

  /** Returns the new code in the clear. This is the only moment it exists outside the player's own records. */
  @Transactional
  fun reissue(accountId: Long): String {
    recoveryCodes.deleteAllByAccountId(accountId)

    val code = generate()
    recoveryCodes.save(RecoveryCode(accountId = accountId, codeHash = hash(code)))

    return code
  }

  /** Whether [rawCode] opens [accountId]. It stays valid until [spend], see [AccountRecoveryService]. */
  @Transactional(readOnly = true)
  fun matches(accountId: Long, rawCode: String): Boolean {
    return recoveryCodes.existsByAccountIdAndCodeHashAndUsedAtIsNull(accountId, hash(rawCode))
  }

  /** Uses up the code that a recovery begun at [startedAt] was opened with. False when it is spent or replaced. */
  @Transactional
  fun spend(accountId: Long, startedAt: LocalDateTime): Boolean {
    return recoveryCodes.spend(accountId, issuedBefore = startedAt, now = LocalDateTime.now()) == 1
  }

  @Transactional(readOnly = true)
  fun hasUnused(accountId: Long): Boolean {
    return recoveryCodes.countByAccountIdAndUsedAtIsNull(accountId) > 0
  }

  /**
   * Six groups of four, drawn from an alphabet with no I, L, O or U: 120 bits, and nothing in it
   * that a player can misread off a printout or confuse with a digit.
   */
  private fun generate(): String {
    // Masking to 5 bits is uniform because the alphabet is exactly 32 symbols wide.
    val body = SecureTokens.randomBytes(CODE_LENGTH)
      .map { ALPHABET[it.toInt() and 0x1F] }
      .joinToString("")

    return body.chunked(GROUP_SIZE).joinToString("-")
  }

  private fun hash(rawCode: String): String {
    return SecureTokens.base64Url(SecureTokens.sha256(normalize(rawCode)))
  }

  companion object {
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTVWXYZ0123456789"
    private const val CODE_LENGTH = 24
    private const val GROUP_SIZE = 4

    /** Players retype these, so grouping, case and stray whitespace must not decide the outcome. */
    fun normalize(rawCode: String): String {
      return rawCode.uppercase().filter { it in ALPHABET }
    }
  }
}
