package net.bestia.login.scenario

import com.fasterxml.jackson.databind.JsonNode
import net.bestia.login.gamelogin.LoginSessionService
import net.bestia.login.webauthn.VirtualAuthenticator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.ResponseEntity
import java.time.LocalDateTime

/**
 * A recovery waits before it takes the account over, and the owner who still has a passkey sees it and can stop
 * it. The security page lists and changes an account's passkeys and recovery code, for an owner passkey only.
 */
class AccountSecurityScenario : BasePasskeyScenario() {

  @Autowired
  private lateinit var loginSessionService: LoginSessionService

  @Test
  fun `the recovery passkey is refused until the wait is over, and the owner's still signs in`() {
    val displayName = uniqueDisplayName()
    val ownerKey = VirtualAuthenticator()
    val owner = register(ownerKey, displayName)
    val thiefKey = VirtualAuthenticator()

    recover(thiefKey, displayName, owner.recoveryCode!!)

    val refused = rawAssertOn(start(), thiefKey, owner.userHandle)
    assertEquals(400, refused.statusCode.value())
    assertTrue(refused.body!!.contains("recovery_pending"))
    assertEquals(200, rawAssertOn(start(), ownerKey, owner.userHandle).statusCode.value())
  }

  @Test
  fun `the old passkeys stop when the wait is over, before the job that completes it has run`() {
    val displayName = uniqueDisplayName()
    val ownerKey = VirtualAuthenticator()
    val owner = register(ownerKey, displayName)
    val replacement = VirtualAuthenticator()
    recover(replacement, displayName, owner.recoveryCode!!)

    committed {
      jdbc.update(
        "UPDATE account_recovery SET completes_at = ? WHERE account_id = (SELECT id FROM account WHERE display_name = ?)",
        LocalDateTime.now().minusSeconds(1),
        displayName
      )
    }

    assertEquals(400, rawAssertOn(start(), ownerKey, owner.userHandle).statusCode.value())
    assertEquals(200, rawAssertOn(start(), replacement, owner.userHandle).statusCode.value())
  }

  @Test
  fun `an owner signing in during the wait is told, and cancelling it voids the recovery and its code`() {
    val displayName = uniqueDisplayName()
    val ownerKey = VirtualAuthenticator()
    val owner = register(ownerKey, displayName)
    val thiefKey = VirtualAuthenticator()
    val thief = recover(thiefKey, displayName, owner.recoveryCode!!)

    val session = start()
    val signedIn = rawAssertOn(session, ownerKey, owner.userHandle)
    assertTrue(mapper.readTree(signedIn.body).hasNonNull("recovery_pending_until"))

    val cancelled = post(SECURITY + "/recovery/cancel", mapOf("session_id" to session.sessionId), session.cookie)
    val newCode = cancelled.get("recovery_code").asText()
    assertEquals(displayName, cancelled.get("display_name").asText())

    elapseRecoveryWait(displayName)
    assertEquals(400, rawAssertOn(start(), thiefKey, owner.userHandle).statusCode.value())
    assertEquals(200, rawAssertOn(start(), ownerKey, owner.userHandle).statusCode.value())
    assertEquals(400, recoverOptions(displayName, thief.recoveryCode).statusCode.value())
    assertEquals(200, recoverOptions(displayName, newCode).statusCode.value())
  }

  @Test
  fun `the security page shows the passkeys and the recent activity`() {
    val key = VirtualAuthenticator()
    val owner = register(key)
    val session = manage(key, owner.userHandle)

    val overview = overview(session)

    assertEquals(1, overview.get("passkeys").size())
    assertTrue(overview.get("passkeys")[0].get("current").asBoolean())
    assertTrue(overview.get("has_recovery_code").asBoolean())
    val types = overview.get("events").map { it.get("type").asText() }
    assertTrue(types.containsAll(listOf("ACCOUNT_CREATED", "RECOVERY_CODE_ISSUED", "SIGNED_IN")), types.toString())
  }

  @Test
  fun `another passkey can be removed, the one that signed the page in cannot`() {
    val first = VirtualAuthenticator()
    val second = VirtualAuthenticator()
    val owner = register(first)
    val enrol = start()
    assertOn(enrol, first, owner.userHandle)
    addCredential(enrol, second)

    val session = manage(first, owner.userHandle)
    val passkeys = overview(session).get("passkeys")
    val current = passkeys.first { it.get("current").asBoolean() }.get("id").asLong()
    val other = passkeys.first { !it.get("current").asBoolean() }.get("id").asLong()

    assertEquals(400, rawPost(SECURITY + "/passkeys/remove", remove(session, current), session.cookie).statusCode.value())
    assertEquals(1, post(SECURITY + "/passkeys/remove", remove(session, other), session.cookie).get("passkeys").size())
    assertEquals(400, rawAssertOn(start(), second, owner.userHandle).statusCode.value())
  }

  @Test
  fun `a passkey can be named and the name cleared again`() {
    val key = VirtualAuthenticator()
    val owner = register(key)
    val session = manage(key, owner.userHandle)
    val id = overview(session).get("passkeys")[0].get("id").asLong()

    val named = post(SECURITY + "/passkeys/rename", rename(session, id, " YubiKey "), session.cookie)
    assertEquals("YubiKey", named.get("passkeys")[0].get("label").asText())

    val cleared = post(SECURITY + "/passkeys/rename", rename(session, id, ""), session.cookie)
    assertTrue(cleared.get("passkeys")[0].get("label").isNull)
  }

  @Test
  fun `a new recovery code replaces the old one`() {
    val displayName = uniqueDisplayName()
    val key = VirtualAuthenticator()
    val owner = register(key, displayName)
    val session = manage(key, owner.userHandle)

    val newCode = post(SECURITY + "/recovery-code", mapOf("session_id" to session.sessionId), session.cookie)
      .get("recovery_code").asText()

    assertNotEquals(owner.recoveryCode, newCode)
    assertEquals(400, recoverOptions(displayName, owner.recoveryCode!!).statusCode.value())
    assertEquals(200, recoverOptions(displayName, newCode).statusCode.value())
  }

  @Test
  fun `a guest passkey signs in but opens neither the security page nor adds passkeys`() {
    val ownerKey = VirtualAuthenticator()
    val guestKey = VirtualAuthenticator()
    val owner = register(ownerKey)
    val enrol = start()
    assertOn(enrol, ownerKey, owner.userHandle)
    addCredential(enrol, guestKey)
    makeLatestPasskeyGuest(owner.userHandle, LocalDateTime.now().plusDays(1))

    val session = start()
    assertOn(session, guestKey, owner.userHandle)

    assertEquals(400, rawPost(SECURITY + "/overview", mapOf("session_id" to session.sessionId), session.cookie).statusCode.value())
    assertEquals(
      400,
      rawPost("/api/v1/webauthn/credentials/options", mapOf("session_id" to session.sessionId), session.cookie)
        .statusCode.value()
    )
  }

  @Test
  fun `an expired guest passkey does not sign in`() {
    val ownerKey = VirtualAuthenticator()
    val guestKey = VirtualAuthenticator()
    val owner = register(ownerKey)
    val enrol = start()
    assertOn(enrol, ownerKey, owner.userHandle)
    addCredential(enrol, guestKey)
    makeLatestPasskeyGuest(owner.userHandle, LocalDateTime.now().minusMinutes(1))

    assertEquals(400, rawAssertOn(start(), guestKey, owner.userHandle).statusCode.value())
  }

  /** The security page is opened to add passkeys, so it is not held to the two minutes after a game sign-in. */
  @Test
  fun `the security page may add a passkey long after its sign-in`() {
    val key = VirtualAuthenticator()
    val owner = register(key)
    val session = manage(key, owner.userHandle)

    committed {
      jdbc.update(
        "UPDATE login_session SET authenticated_at = ? WHERE id_hash = ?",
        LocalDateTime.now().minusMinutes(10),
        loginSessionService.hash(session.sessionId)
      )
    }

    addCredential(session, VirtualAuthenticator())
    assertEquals(2, overview(session).get("passkeys").size())
  }

  @Test
  fun `the security page refuses a browser it is not bound to`() {
    val key = VirtualAuthenticator()
    val owner = register(key)
    val session = manage(key, owner.userHandle)

    assertEquals(400, rawPost(SECURITY + "/overview", mapOf("session_id" to session.sessionId)).statusCode.value())
  }

  private fun manage(authenticator: VirtualAuthenticator, userHandle: ByteArray): StartedSession {
    val session = start(intent = "MANAGE")
    assertOn(session, authenticator, userHandle)

    return session
  }

  private fun overview(session: StartedSession): JsonNode {
    return post(SECURITY + "/overview", mapOf("session_id" to session.sessionId), session.cookie)
  }

  private fun remove(session: StartedSession, passkeyId: Long): Map<String, Any> {
    return mapOf("session_id" to session.sessionId, "passkey_id" to passkeyId)
  }

  private fun rename(session: StartedSession, passkeyId: Long, label: String): Map<String, Any> {
    return mapOf("session_id" to session.sessionId, "passkey_id" to passkeyId, "label" to label)
  }

  private fun recoverOptions(displayName: String, code: String): ResponseEntity<String> {
    val session = start()

    return rawPost(
      "/api/v1/webauthn/recover/options",
      mapOf("session_id" to session.sessionId, "display_name" to displayName, "recovery_code" to code),
      session.cookie
    )
  }

  private fun makeLatestPasskeyGuest(userHandle: ByteArray, expiresAt: LocalDateTime) {
    committed {
      jdbc.update(
        "UPDATE webauthn_credential SET role = 'GUEST', expires_at = ? WHERE id = (" +
          "SELECT MAX(c.id) FROM (SELECT * FROM webauthn_credential) c " +
          "JOIN webauthn_user u ON u.account_id = c.account_id WHERE u.user_handle = ?)",
        expiresAt,
        userHandle
      )
    }
  }

  private companion object {
    const val SECURITY = "/api/v1/account/security"
  }
}
