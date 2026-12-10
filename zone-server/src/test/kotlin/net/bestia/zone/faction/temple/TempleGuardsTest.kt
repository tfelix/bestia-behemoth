package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.stronghold.TrackProgress
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TempleGuardsTest {

  private val world = testWorld()
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val coins = mockk<CoinPayments> { every { pay(any(), any(), any(), any(), any()) } returns true }
  private val guards = TempleGuards(
    temples,
    bestias = mockk { every { byIdentifier(any()) } returns mockk { every { id } returns 114L } },
    spawner = mockk<BestiaEntitySpawner> {
      every { spawnMob(world, any(), any(), persistent = false, homePosition = any(), level = any()) } answers {
        world.createEntity { id ->
          add(id, Position.fromVec3(arg<Vec3L>(2)))
          add(id, Level(arg<Int>(9)))
        }
      }
    },
    coins = coins,
    config = FactionConfig(),
  )

  private val temple = Temple(
    40L, Faction.ETERNITY, 4, Vec3L(100, 200, 30), 5L, Instant.EPOCH, Instant.EPOCH, standing = true,
    defense = TrackProgress(4, 0),
  )

  init {
    temples.put(temple)
  }

  @Test
  fun `a temple keeps more guards as it is fortified, twice as many at a citadel`() {
    assertEquals(4, guards.capOf(temple))
    assertEquals(8, guards.capOf(temple.copy(citadel = true)))
    assertEquals(62, guards.levelOf(temple))
  }

  @Test
  fun `guards that left the world with their cell are not counted as fallen`() {
    val hired = temple.copy(guards = 2)
    temples.put(hired)
    guards.raise(world, hired)

    guardsStanding().forEach(world::evict)
    guards.forget(40L)
    guards.watch(world)

    assertEquals(2, temples.of(40L)!!.guards)
  }

  @Test
  fun `a member pays the world reserve for a guard of its Order, who stands at once`() {
    val member = member(Faction.ETERNITY)

    assertNull(guards.hire(world, member, 40L))

    verify { coins.pay(world, member, 9L, 20_000L, CoinSource.TEMPLE) }
    assertEquals(1, temples.of(40L)!!.guards)
    val guard = guardsStanding().single()
    assertEquals(TempleGuard(40L), world.get(guard, TempleGuard::class))
    assertEquals(FactionOwned(Faction.ETERNITY), world.get(guard, FactionOwned::class))
    assertTrue(world.has(guard, OrderNpc::class))
    assertEquals(62, world.get(guard, Level::class)!!.level)
  }

  @Test
  fun `no more guards than the cap, and none for a rival`() {
    temples.put(temple.copy(guards = 4))

    assertEquals(OpError.TEMPLE_GUARDS_FULL, guards.hire(world, member(Faction.ETERNITY), 40L))
    assertEquals(OpError.FACTION_NOT_SWORN, guards.hire(world, member(Faction.CHAOS), 40L))
  }

  @Test
  fun `a killed guard is gone for good`() {
    temples.put(temple.copy(guards = 2))
    guards.raise(world, temples.of(40L)!!)
    world.destroy(guardsStanding().first())

    guards.watch(world)

    assertEquals(1, temples.of(40L)!!.guards)
    assertEquals(1, guardsStanding().size)
  }

  private fun guardsStanding(): List<EntityId> {
    val found = ArrayList<EntityId>()
    world.each(TempleGuard::class) { id, _ -> found.add(id) }

    return found
  }

  private fun member(faction: Faction): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = 9L, name = "Ash"))
      add(id, FactionMembership(faction))
    }
  }
}
