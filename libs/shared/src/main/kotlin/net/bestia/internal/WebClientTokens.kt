package net.bestia.internal

/**
 * The web client's access token: minted by the login server, checked by the api-server. Signed with a key of
 * its own (`jwt.web-client-secret`), so neither the token nor the key that checks it can open a zone.
 */
object WebClientTokens {
  const val ISSUER = "login"
  const val AUDIENCE = "web-client"
}
