package net.bestia.login.webauthn

import java.time.LocalDateTime

/**
 * A passkey made with a recovery code, used before the recovery wait is over. Named to the page, like
 * [UnknownCredentialException]: only the holder of that passkey can trigger it, and they were told the date.
 */
class RecoveryPendingException(val usableFrom: LocalDateTime) :
  WebAuthnException("Passkey belongs to a recovery that completes at $usableFrom")
