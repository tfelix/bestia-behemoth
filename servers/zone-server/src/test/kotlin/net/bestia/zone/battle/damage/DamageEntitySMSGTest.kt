package net.bestia.zone.battle.damage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DamageEntitySMSGTest {

  @Test
  fun `a blow is never shown as more hits than it deals damage`() {
    assertEquals(5, shownHits(damage = 25, div = 5))
    assertEquals(2, shownHits(damage = 2, div = 5))
    assertEquals(1, shownHits(damage = 0, div = 1))
  }

  private fun shownHits(damage: Int, div: Int): Int {
    val message = DamageEntitySMSG(
      entityId = 1, sourceEntityId = 2, attackId = 4, damage = damage, div = div, skillLevel = 5,
      type = DamageEntitySMSG.DamageType.NORMAL
    )

    return message.toBnetEnvelope().damageEntity.div
  }
}
