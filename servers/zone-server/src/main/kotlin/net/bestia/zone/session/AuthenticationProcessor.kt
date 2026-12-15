package net.bestia.zone.session

import net.bestia.account.Authority
import net.bestia.protocol.EnvelopeProto

interface AuthenticationProcessor {

  sealed class Authentication
  data object AuthenticationFailed : Authentication()
  data class AuthenticationSuccess(
    val accountId: Long,
    val authorities: Set<Authority>,
  ) : Authentication()

  fun authenticate(msg: EnvelopeProto.Envelope): Authentication
}
