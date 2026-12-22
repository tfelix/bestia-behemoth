package net.bestia.zone.battle.ecs.status

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/** What it shares with health is covered by [HealthTest]. */
class ManaTest {

  @Test
  fun `toEntityMessage creates correct ManaComponentSMSG`() {
    val mana = Mana(75, 150)
    val entityId = 12345L

    val message = mana.toEntityMessage(entityId)

    assertTrue(message is ManaComponentSMSG)
    val manaMessage = message as ManaComponentSMSG
    assertEquals(entityId, manaMessage.entityId)
    assertEquals(75, manaMessage.current)
    assertEquals(150, manaMessage.max)
  }
}
