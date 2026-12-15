package net.bestia.login.gamelogin

/** Which page the browser lands on. It changes nothing about how the session is verified. */
enum class LoginIntent {
  LOGIN,
  REGISTER,

  /** The account security page; signed in, the session lives `game-login.manage-session-seconds`. */
  MANAGE
}
