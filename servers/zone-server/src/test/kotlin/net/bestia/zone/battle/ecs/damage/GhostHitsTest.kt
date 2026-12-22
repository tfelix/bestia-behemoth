package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.damage.HitKind
import net.bestia.zone.battle.damage.HitReach
import kotlin.test.Test
import kotlin.test.assertEquals

class GhostHitsTest {

  @Test
  fun `hits come back as they were sent`() {
    val hits = listOf(
      IncomingDamage.DamageAmount(12, sourceEntityId = 501L, HitKind.physical(HitReach.RANGED, Element.FIRE)),
      IncomingDamage.DamageAmount(0, sourceEntityId = -3L),
      IncomingDamage.DamageAmount(40_000, sourceEntityId = 502L, HitKind.magic(Element.WATER), critical = true),
    )

    val received = GhostHits.decode(GhostHits(targetId = 77L, hits).encode())

    assertEquals(77L, received.targetId)
    assertEquals(hits, received.hits)
  }
}
