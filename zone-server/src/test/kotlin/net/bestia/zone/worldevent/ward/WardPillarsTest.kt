package net.bestia.zone.worldevent.ward

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.place.Province
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredWard
import net.bestia.zone.worldevent.rift.RiftConfig
import net.bestia.zone.worldevent.rift.Rifts
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WardPillarsTest {

  private val world = testWorld()
  private val standing = ArrayList<StoredWard>()
  private val site = mockk<WorldObjectSite>()
  private val wards = mockk<Wards>(relaxed = true) {
    every { all() } answers { standing.toList() }
    every { raise(any(), any(), any()) } answers { StoredWard(ownerMasterId = secondArg()).also { standing += it } }
    every { siteOf(any()) } returns site
  }
  private val takedown = mockk<WardTakedown>(relaxed = true)
  private val activeRifts = ArrayList<StoredRift>()
  private val rifts = mockk<Rifts> { every { active() } answers { activeRifts.toList() } }
  private val residency = mockk<WorldObjectResidencyService>(relaxed = true)
  private val lootItems = mockk<LootItemEntitySpawner>(relaxed = true)
  private val items = mockk<ItemTemplateRegistry> { every { idOf("mana_crystal") } returns 77 }
  private val provinces = mockk<ProvinceService> {
    every { provinceAt(any(), any()) } returns Province(6, "Downs", Province.Seat(Province.SeatKind.WILD, Vec2d(0.0, 0.0), 0), listOf(0))
  }
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 1.0 }
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val sut = WardPillars(
    wards, takedown, WardConfig(), rifts, RiftConfig(), ManaField(), residency, lootItems, items, provinces,
    worldService, events, out,
  )

  private val caster = world.createEntity { id ->
    add(id, Account(accountId = 7))
    add(id, Master(masterId = 1, name = "Ada"))
    add(id, Position.fromVec3(Vec3L(5_000, 5_000, 10)))
  }

  @Test
  fun `a ward rises where the caster stands, holding what its circle can give`() {
    assertNull(sut.refusal(world, caster))
    assertTrue(sut.raise(world, caster))

    verify { wards.raise(Vec3L(5_000, 5_000, 10), 1, match { it > 0.0 }) }
    verify { residency.placeNow(world, site) }
  }

  @Test
  fun `raising a new ward takes the caster's old one down`() {
    val old = ward(x = 9_000, owner = 1)

    sut.raise(world, caster)

    verify { takedown.takeDown(world, old) }
  }

  @Test
  fun `no ward rises within 300 m of another master's ward`() {
    ward(x = 5_250, owner = 2)

    assertEquals(OpError.FACTION_WARD_TOO_CLOSE, sut.refusal(world, caster))
    assertFalse(sut.raise(world, caster))
    verify { out.sendToPlayer(7, OperationErrorSMSG(OpError.FACTION_WARD_TOO_CLOSE)) }
    verify(exactly = 0) { wards.raise(any(), any(), any()) }
  }

  @Test
  fun `no ward rises inside a rift's pull`() {
    activeRifts += StoredRift(x = 5_100.0, y = 5_000.0, phase = StoredRift.Phase.KNOT)

    assertEquals(OpError.FACTION_WARD_IN_RIFT, sut.refusal(world, caster))
  }

  @Test
  fun `beside a ward that is not full yet, the cast is refused`() {
    ward(x = 5_002, owner = 2)

    assertEquals(OpError.FACTION_WARD_NOT_FULL, sut.refusal(world, caster))
  }

  @Test
  fun `beside a full ward, the cast empties it into Mana Crystals`() {
    val full = ward(x = 5_002, owner = 2).also { it.chargeMotes = 500.0; it.fullSinceSecond = 40 }

    assertNull(sut.refusal(world, caster))
    assertTrue(sut.raise(world, caster))

    assertEquals(0.0, full.chargeMotes)
    assertFalse(full.isFull)
    verify { lootItems.spawnLootItem(world, 77, 20, Vec3L(5_002, 5_000, 10)) }
    verify { wards.saveAll(listOf(full)) }
    verify { events.publishEvent(WardEmptiedEvent(6, caster, Vec3L(5_002, 5_000, 10))) }
    verify(exactly = 0) { wards.raise(any(), any(), any()) }
  }

  private fun ward(x: Long, owner: Long): StoredWard {
    return StoredWard(x = x, y = 5_000, z = 10, ownerMasterId = owner, capacityMotes = 500.0).also { standing += it }
  }
}
