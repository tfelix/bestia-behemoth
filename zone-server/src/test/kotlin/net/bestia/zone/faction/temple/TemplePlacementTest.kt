package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.worldgen.place.Province
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.battle.ProtectedZones
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TemplePlacementTest {

  private val world = testWorld()

  /** Province 1 is the wild west of x = 0, province 2 grew from a town at (5000, 0), province 3 is a start town's. */
  private val wild = Province(1, "Wilds", Province.Seat(Province.SeatKind.LANDMARK, Vec2d(-5_000.0, 0.0), 1), listOf(1))
  private val town = Province(2, "Ashfen", Province.Seat(Province.SeatKind.TOWN, Vec2d(5_000.0, 0.0), 2), listOf(2))
  private val start = Province(3, "Haven", Province.Seat(Province.SeatKind.CITY, Vec2d(0.0, 50_000.0), 3), listOf(3))
  private val provinces = mockk<ProvinceService> {
    every { provinceAt(any(), any()) } answers {
      when {
        secondArg<Double>() > 40_000 -> start
        firstArg<Double>() < 0 -> wild
        else -> town
      }
    }
    every { isSanctuary(any()) } answers { firstArg<Province>() == start }
  }
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 1.0 }
  private val config = FactionConfig(temples = FactionConfig.Temples(minTempleDistanceMetres = 1500.0, minTownDistanceMetres = 400.0))
  private val protectedZones = ProtectedZones(worldService)
  private val sut = TemplePlacement(temples, provinces, protectedZones, worldService, config)

  @Test
  fun `a member may lay a Cornerstone in the wild`() {
    assertNull(sut.refusal(world, member(Faction.CHAOS), Vec3L(-3_000, 0, 0)))
  }

  @Test
  fun `only a sworn master may lay one`() {
    val unsworn = world.createEntity { id -> add(id, FactionMembership()) }

    assertEquals(OpError.FACTION_NOT_SWORN, sut.refusal(world, unsworn, Vec3L(-3_000, 0, 0)))
  }

  @Test
  fun `never in a start province, and away from the province's town`() {
    val chaos = member(Faction.CHAOS)

    assertEquals(OpError.TEMPLE_IN_SANCTUARY, sut.refusal(world, chaos, Vec3L(0, 50_000, 0)))
    assertEquals(OpError.TEMPLE_TOO_CLOSE_TO_TOWN, sut.refusal(world, chaos, Vec3L(5_300, 0, 0)))
    assertNull(sut.refusal(world, chaos, Vec3L(5_500, 0, 0)))
  }

  @Test
  fun `never inside a ward stone's field, even outside a start province`() {
    protectedZones.onStoneRaised(stone = 1, at = Vec3L(-6_000, 0, 0))

    assertEquals(OpError.IN_PROTECTED_ZONE, sut.refusal(world, member(Faction.CHAOS), Vec3L(-3_000, 0, 0)))
    assertNull(sut.refusal(world, member(Faction.CHAOS), Vec3L(-2_000, 0, 0)))
  }

  @Test
  fun `one temple per Order in a province, and away from every other temple`() {
    temples.put(temple(Faction.CHAOS, province = 1, at = Vec3L(-9_000, 0, 0)))

    assertEquals(OpError.TEMPLE_ONE_PER_PROVINCE, sut.refusal(world, member(Faction.CHAOS), Vec3L(-3_000, 0, 0)))
    assertEquals(OpError.TEMPLE_TOO_CLOSE_TO_TEMPLE, sut.refusal(world, member(Faction.ETERNITY), Vec3L(-8_000, 0, 0)))
    assertNull(sut.refusal(world, member(Faction.ETERNITY), Vec3L(-3_000, 0, 0)))
  }

  @Test
  fun `an Order raises its one citadel once three of its temples stand`() {
    listOf(-20_000L, -30_000L).forEachIndexed { i, x -> temples.put(temple(Faction.CHAOS, province = 1, at = Vec3L(x, 0, 0)).copy(siteStructureId = 10L + i, standing = true)) }

    assertEquals(OpError.CITADEL_NEEDS_TEMPLES, sut.refusal(world, member(Faction.CHAOS), Vec3L(5_500, 0, 0), citadel = true))

    temples.put(temple(Faction.CHAOS, province = 1, at = Vec3L(-40_000, 0, 0)).copy(siteStructureId = 12L, standing = true))
    assertNull(sut.refusal(world, member(Faction.CHAOS), Vec3L(5_500, 0, 0), citadel = true))

    temples.put(temple(Faction.CHAOS, province = 2, at = Vec3L(9_000, 0, 0)).copy(siteStructureId = 13L, citadel = true))
    assertEquals(OpError.CITADEL_EXISTS, sut.refusal(world, member(Faction.CHAOS), Vec3L(5_500, 0, 0), citadel = true))
  }

  private fun member(faction: Faction): EntityId {
    return world.createEntity { id -> add(id, FactionMembership(faction)) }
  }

  private fun temple(faction: Faction, province: Int, at: Vec3L): Temple {
    return Temple(siteStructureId = 9, faction, province, at, placedByMasterId = 1, Instant.EPOCH, Instant.EPOCH)
  }
}
