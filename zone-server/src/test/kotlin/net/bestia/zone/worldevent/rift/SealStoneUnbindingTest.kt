package net.bestia.zone.worldevent.rift

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.place.Province
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.persistence.StoredSealStone
import net.bestia.zone.worldevent.persistence.StoredWard
import net.bestia.zone.worldevent.ward.WardTakedown
import net.bestia.zone.worldevent.ward.Wards
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SealStoneUnbindingTest {

  private val world = testWorld()
  private val stone = StoredSealStone(x = 100, y = 200, z = 5, motes = 4_000.0)
  private val stones = mockk<SealStones> { every { all() } returns listOf(stone) }
  private val shattering = mockk<SealStoneShattering>(relaxed = true)
  private val ward = StoredWard(x = 300, y = 200, z = 5, ownerMasterId = 3, capacityMotes = 1_000.0)
  private val wards = mockk<Wards> { every { all() } returns listOf(ward) }
  private val wardTakedown = mockk<WardTakedown>(relaxed = true)
  private val provinces = mockk<ProvinceService> {
    every { provinceAt(any(), any()) } returns Province(6, "Downs", Province.Seat(Province.SeatKind.WILD, Vec2d(0.0, 0.0), 0), listOf(0))
  }
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 1.0 }
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val sut = SealStoneUnbinding(stones, shattering, wards, wardTakedown, provinces, worldService, events, out)

  private val caster = world.createEntity { id -> add(id, Account(accountId = 7)) }

  @Test
  fun `Unbind breaks the seal stone beside the spot it is aimed at and tells who broke it`() {
    assertTrue(sut.unbind(world, caster, Vec3L(102, 201, 5)))

    verify { shattering.shatter(world, stone) }
    verify { events.publishEvent(SealStoneBrokenEvent(provinceIndex = 6, breakerEntityId = caster, at = Vec3L(100, 200, 5))) }
  }

  @Test
  fun `Unbind takes down a ward pillar the same way and counts it as a broken store`() {
    assertTrue(sut.unbind(world, caster, Vec3L(301, 199, 5)))

    verify { wardTakedown.takeDown(world, ward) }
    verify(exactly = 0) { shattering.shatter(any(), any()) }
    verify { events.publishEvent(SealStoneBrokenEvent(provinceIndex = 6, breakerEntityId = caster, at = Vec3L(300, 200, 5))) }
  }

  @Test
  fun `aimed where no stone stands, nothing breaks and the caster learns why`() {
    assertFalse(sut.unbind(world, caster, Vec3L(110, 200, 5)))

    verify(exactly = 0) { shattering.shatter(any(), any()) }
    verify(exactly = 0) { wardTakedown.takeDown(any(), any()) }
    verify { out.sendToPlayer(7, OperationErrorSMSG(OpError.FACTION_NO_SEAL_STONE)) }
  }
}
