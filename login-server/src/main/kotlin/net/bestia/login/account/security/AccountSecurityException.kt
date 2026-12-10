package net.bestia.login.account.security

/** A security page request that was refused. The message is for the log; the page gets a fixed string. */
class AccountSecurityException(message: String) : Exception(message)
