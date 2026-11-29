package net.bestia.zone.faction.deed

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.worldevent.rift.RiftCollapsedEvent
import net.bestia.zone.worldevent.rift.RiftKindledEvent
import net.bestia.zone.worldevent.rift.RiftSealedEvent
import net.bestia.zone.worldevent.rift.RiftTemperHeldEvent
import net.bestia.zone.worldevent.rift.RiftTemperedEvent
import net.bestia.zone.worldevent.rift.SealStoneBrokenEvent
import org.junit.jupiter.api.Test

class RiftDeedsTest {

  private val world = mockk<World>()
  private val view = mockk<WorldView> {
    every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(world) }
  }
  private val deeds = mockk<FactionDeeds>(relaxed = true)
  private val sut = RiftDeeds(deeds, view)

  @Test
  fun `a seal is a deed at the rift, and its seal stone a second one at the stone`() {
    sut.onSealed(RiftSealedEvent(riftId = 4, provinceIndex = 3, sealerEntityId = 11, at = GATE))

    verify { deeds.record(world, 11, FactionDeed.RIFT_SEALED, 3, DeedSite("rift:4", GATE)) }
    verify { deeds.record(world, 11, FactionDeed.STORE_RAISED, 3, DeedSite(STONE_SITE, GATE)) }
  }

  @Test
  fun `breaking a seal stone is a deed at the same stone`() {
    sut.onStoneBroken(SealStoneBrokenEvent(provinceIndex = 3, breakerEntityId = 14, at = GATE))

    verify { deeds.record(world, 14, FactionDeed.STORE_BROKEN, 3, DeedSite(STONE_SITE, GATE)) }
  }

  @Test
  fun `a Kindle is a deed at the same rift`() {
    sut.onKindled(RiftKindledEvent(riftId = 4, provinceIndex = 3, kindlerEntityId = 12, at = GATE))

    verify { deeds.record(world, 12, FactionDeed.RIFT_KINDLED, 3, DeedSite("rift:4", GATE)) }
  }

  @Test
  fun `a Temper is its temperer's deed at the rift, every further hour the Circle's`() {
    sut.onTempered(RiftTemperedEvent(riftId = 4, provinceIndex = 3, tempererEntityId = 13, at = GATE))
    sut.onTemperHeld(RiftTemperHeldEvent(riftId = 4, provinceIndex = 3))

    verify { deeds.record(world, 13, FactionDeed.RIFT_TEMPERED, 3, DeedSite("rift:4", GATE)) }
    verify { deeds.creditContested(FactionDeed.RIFT_TEMPERED, 3) }
  }

  @Test
  fun `only a kindled rift that collapses pays Chaos its bonus`() {
    sut.onCollapsed(RiftCollapsedEvent(riftId = 4, provinceIndex = 3, kindles = 0))
    verify(exactly = 0) { deeds.credit(any(), any()) }

    sut.onCollapsed(RiftCollapsedEvent(riftId = 5, provinceIndex = 3, kindles = 2))
    verify { deeds.credit(FactionDeed.KINDLED_RIFT_COLLAPSED, 3) }
  }

  private companion object {
    val GATE = Vec3L(1, 2, 3)
    const val STONE_SITE = "stone:1:2:3"
  }
}
