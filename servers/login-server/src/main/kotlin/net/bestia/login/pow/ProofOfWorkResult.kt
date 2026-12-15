package net.bestia.login.pow

enum class ProofOfWorkResult {
  OK,
  MISSING,

  /** Not a solution of a challenge this server signed. */
  INVALID,
  EXPIRED,

  /** Solved while the server was calm, but spent under load: it may have been stockpiled for a burst. */
  TOO_EASY,
  REPLAYED,
}
