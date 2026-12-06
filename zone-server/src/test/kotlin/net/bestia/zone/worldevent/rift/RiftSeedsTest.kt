package net.bestia.zone.worldevent.rift

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RiftSeedsTest {

  private val world = testWorld()
  private val seed = StoredRift(x = 130.0, y = 200.0, provinceIndex = 3, phase = Phase.KNOT, reservoir = 900.0)
    .also { it.id = 4; it.opensAtSecond = NOW + 10 * HOUR }
  private val rifts = mockk<Rifts>(relaxed = true) { every { active() } returns listOf(seed) }
  private val clock = mockk<BestiaClock> {
    every { speedFactor } returns 3.0
    every { now().absoluteSecond } returns NOW
  }
  private val ground = mockk<RiftGround> { every { at(130.0, 200.0) } returns Vec3L(130, 200, 7) }
  private val site = mockk<WorldObjectSite>()
  private val sealStones = mockk<SealStones> { every { raise(any(), any(), any()) } returns site }
  private val residency = mockk<WorldObjectResidencyService>(relaxed = true)
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 1.0 }
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val sut = RiftSeeds(
    rifts, ManaField(), RiftConfig(), clock, ground, sealStones, residency, worldService, events, out,
  )

  private val caster = world.createEntity { id ->
    add(id, Account(accountId = 7))
    add(id, Position.fromVec3(Vec3L(100, 200, 5)))
  }

  @Test
  fun `a seed counts as near within 60 m and not beyond`() {
    assertTrue(sut.seedNear(world, caster))

    seed.x = 161.0
    assertFalse(sut.seedNear(world, caster))
  }

  @Test
  fun `Quicken the Seed opens the rift at the next step`() {
    assertTrue(sut.quicken(world, caster, potency = 100))

    assertEquals(NOW, seed.opensAtSecond)
    verify { events.publishEvent(RiftSeedQuickenedEvent(4, 3, caster, Vec3L(100, 200, 5))) }
  }

  @Test
  fun `Seal the Seed ends it in a seal stone holding what it gathered`() {
    assertTrue(sut.seal(world, caster, potency = 100))

    assertEquals(Phase.SEALED, seed.phase)
    assertEquals(0.0, seed.reservoir)
    verify { sealStones.raise(Vec3L(130, 200, 7), 900.0, NOW) }
    verify { residency.placeNow(world, site) }
    verify { rifts.saveAll(listOf(seed)) }
    verify { events.publishEvent(RiftSeedSealedEvent(4, 3, caster, Vec3L(130, 200, 7))) }
  }

  @Test
  fun `Hold the Seed stops it for 8 real hours at the cast's Potency`() {
    assertTrue(sut.hold(world, caster, potency = 150))

    assertEquals(NOW + 8 * 3 * HOUR, seed.temperedUntilSecond)
    assertEquals(150, seed.temperPotency)
    assertEquals(NOW + 3 * HOUR, seed.nextTemperDeedSecond)
    verify { events.publishEvent(RiftSeedHeldEvent(4, 3, caster, Vec3L(100, 200, 5))) }
  }

  @Test
  fun `a hold turns away a weaker rite and the caster learns why`() {
    held(potency = 150)

    assertFalse(sut.seal(world, caster, potency = 150))

    assertEquals(Phase.KNOT, seed.phase)
    verify { out.sendToPlayer(7, OperationErrorSMSG(OpError.FACTION_RIFT_SEED_HELD)) }
  }

  @Test
  fun `a stronger rite breaks the hold and goes through`() {
    held(potency = 150)

    assertTrue(sut.quicken(world, caster, potency = 151))

    assertEquals(0L, seed.temperedUntilSecond)
    assertEquals(NOW, seed.opensAtSecond)
  }

  @Test
  fun `with no seed near, nothing happens and the caster learns why`() {
    seed.phase = Phase.OPEN

    assertFalse(sut.quicken(world, caster, potency = 100))

    verify { out.sendToPlayer(7, OperationErrorSMSG(OpError.FACTION_NO_RIFT_SEED)) }
  }

  @Test
  fun `every real hour a hold lasts is told once, and a spent hold is cleared`() {
    held(potency = 150)

    sut.tend(seed, now = NOW + 3 * HOUR - 1)
    sut.tend(seed, now = NOW + 3 * HOUR)
    sut.tend(seed, now = NOW + 3 * HOUR + 60)
    verify(exactly = 1) { events.publishEvent(RiftSeedHoldHeldEvent(4, 3)) }

    sut.tend(seed, now = NOW + 24 * HOUR)
    assertEquals(0L, seed.temperedUntilSecond)
  }

  private fun held(potency: Int) {
    seed.temperedUntilSecond = NOW + 24 * HOUR
    seed.temperPotency = potency
    seed.nextTemperDeedSecond = NOW + 3 * HOUR
  }

  private companion object {
    const val NOW = 1_000_000L
    const val HOUR = 3600L
  }
}
