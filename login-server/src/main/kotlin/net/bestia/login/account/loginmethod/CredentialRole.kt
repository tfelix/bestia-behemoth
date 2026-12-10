package net.bestia.login.account.loginmethod

enum class CredentialRole {
  /** Signs in, and manages the account: passkeys, the recovery code, guests. */
  OWNER,

  /** Signs in to play, until its expiry. Manages nothing. */
  GUEST
}
