package net.bestia.login.scenario

import net.bestia.login.webauthn.VirtualAuthenticator
import net.bestia.login.zone.KickStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * A recovery means the owner lost control of their passkeys. Whoever holds one may be half way through a
 * login at that moment, and that login must not finish either.
 */
class AccountTerminationScenario : BasePasskeyScenario() {

  @Autowired
  private lateinit var kicks: KickStream

  /** A thief already in the game keeps playing until the zone ends the connection. */
  @Test
  fun `the zones are told to kick the account when its owner recovers`() {
    val displayName = uniqueDisplayName()
    val owner = register(VirtualAuthenticator(), displayName)
    val accountId = accountIdOf(exchange(owner.code, owner.verifier))

    recover(VirtualAuthenticator(), displayName, owner.recoveryCode!!)

    assertEquals(listOf("RECOVERED"), kicks.ordersFor(accountId).map { it.reason })
  }

  @Test
  fun `a thief's signed-in page cannot finish once the owner recovers`() {
    val displayName = uniqueDisplayName()
    val stolen = VirtualAuthenticator()
    val owner = register(stolen, displayName)
    val thief = start()
    assertOn(thief, stolen, owner.userHandle)

    recover(VirtualAuthenticator(), displayName, owner.recoveryCode!!)
    val late = rawPost("/api/v1/auth/session/complete", mapOf("session_id" to thief.sessionId), thief.cookie)

    assertEquals(400, late.statusCode.value())
  }

  @Test
  fun `a code the thief already holds cannot be exchanged once the owner recovers`() {
    val displayName = uniqueDisplayName()
    val stolen = VirtualAuthenticator()
    val owner = register(stolen, displayName)
    val thief = start()
    assertOn(thief, stolen, owner.userHandle)
    val code = completeAndTakeCode(thief)

    recover(VirtualAuthenticator(), displayName, owner.recoveryCode!!)

    assertEquals(400, rawExchange(code, thief.verifier).statusCode.value())
  }

  @Test
  fun `a recovered account no longer accepts the passkeys it had before`() {
    val displayName = uniqueDisplayName()
    val stolen = VirtualAuthenticator()
    val owner = register(stolen, displayName)

    recover(VirtualAuthenticator(), displayName, owner.recoveryCode!!)
    elapseRecoveryWait(displayName)

    assertEquals(400, rawAssertOn(start(), stolen, owner.userHandle).statusCode.value())
  }

  @Test
  fun `the passkey made during a recovery signs in once the wait is over`() {
    val displayName = uniqueDisplayName()
    val owner = register(VirtualAuthenticator(), displayName)
    val replacement = VirtualAuthenticator()

    recover(replacement, displayName, owner.recoveryCode!!)
    elapseRecoveryWait(displayName)

    assertEquals(200, rawAssertOn(start(), replacement, owner.userHandle).statusCode.value())
  }
}
