package net.bestia.login.account.security

enum class SecurityEventType {
  ACCOUNT_CREATED,
  SIGNED_IN,
  PASSKEY_ADDED,
  PASSKEY_RENAMED,
  PASSKEY_REMOVED,
  RECOVERY_CODE_ISSUED,

  /** The recovery code was spent; every session of the account was ended. */
  RECOVERY_CODE_USED,

  /** A passkey was made with the code and waits for the end of the recovery wait. */
  RECOVERY_PENDING,
  RECOVERY_CANCELLED,
  RECOVERY_COMPLETED
}
