package net.bestia.zone.townworks.sign

import net.bestia.zone.townworks.TownWork
import net.bestia.zone.script.ScriptArgKeys
import net.bestia.zone.script.ScriptArgs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TownSignRequestTest {

  @Test
  fun `a plain click opens the sign`() {
    assertEquals(TownSignRequest.Open, TownSignRequest.parse(ScriptArgs.EMPTY))
  }

  @Test
  fun `a donation names the work and the coins`() {
    val args = ScriptArgs.of(ScriptArgKeys.ACTION to "donate", ScriptArgKeys.WORK to "POST_OFFICE_UPGRADE", ScriptArgKeys.AMOUNT to 500L)

    assertEquals(TownSignRequest.Donate(TownWork.POST_OFFICE_UPGRADE, 500), TownSignRequest.parse(args))
  }

  @Test
  fun `a donation of an unknown work or of no coins is refused`() {
    assertNull(TownSignRequest.parse(ScriptArgs.of(ScriptArgKeys.ACTION to "donate", ScriptArgKeys.WORK to "MOAT", ScriptArgKeys.AMOUNT to 500L)))
    assertNull(TownSignRequest.parse(ScriptArgs.of(ScriptArgKeys.ACTION to "donate", ScriptArgKeys.WORK to "POST_OFFICE_UPGRADE", ScriptArgKeys.AMOUNT to 0L)))
  }
}
