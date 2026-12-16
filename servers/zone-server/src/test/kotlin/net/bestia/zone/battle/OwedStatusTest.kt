package net.bestia.zone.battle

import net.bestia.zone.battle.status.RemovalReason
import kotlin.test.Test
import kotlin.test.assertEquals

class OwedStatusTest {

  @Test
  fun `a status change comes back as it was sent`() {
    val changes = listOf(
      StatusDue.Apply(7, level = 3, sourceEntityId = 501L, durationSeconds = 12.5, amount = 2, potency = 40, pricePaid = true),
      StatusDue.Apply(8, level = 1, sourceEntityId = null, durationSeconds = null, amount = 0, potency = 0, pricePaid = false),
      StatusDue.Remove(7, RemovalReason.DISPELLED, from = null),
      StatusDue.Remove(7, RemovalReason.CANCELLED, from = 501L),
    )

    assertEquals(changes, changes.map { OwedStatus.decode(OwedStatus.encode(it)) })
  }
}
