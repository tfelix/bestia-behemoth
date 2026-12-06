package net.bestia.zone.faction.skill

import io.mockk.every
import io.mockk.mockk
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.RiftSeedRites
import net.bestia.zone.ecs.core.testWorld
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SeedRiteTest {

  private val world = testWorld()
  private val seeds = mockk<RiftSeedRites> { every { seedNear(any(), any()) } returns false }

  @Test
  fun `the seed rites are refused at once without a ritual's charge`() {
    val caster = world.createEntity { }

    listOf(FactionQuickenTheSeed(seeds), FactionSealTheSeed(seeds), FactionHoldTheSeed(seeds)).forEach {
      assertEquals(OpError.FACTION_RITE_NEEDS_CHARGE, it.checkCastStart(world, caster, skillLevel = 1))
    }
  }

  @Test
  fun `with a charge but no rift seed near, the rite is refused before it is paid`() {
    val caster = world.createEntity { id ->
      add(id, StatusEffects().apply {
        applyEffect(StatusEffectId.RITUAL_CHARGE.id, StackBehavior.REFRESH_DURATION, 1, null, durationSeconds = 60.0, isSyncedToClient = false)
      })
    }

    assertEquals(OpError.FACTION_NO_RIFT_SEED, FactionSealTheSeed(seeds).checkCastStart(world, caster, skillLevel = 1))

    every { seeds.seedNear(any(), any()) } returns true
    assertNull(FactionSealTheSeed(seeds).checkCastStart(world, caster, skillLevel = 1))
  }
}
