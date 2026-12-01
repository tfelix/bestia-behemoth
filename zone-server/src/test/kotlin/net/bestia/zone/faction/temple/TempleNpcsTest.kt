package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TempleNpcsTest {

  private val world = testWorld()
  private var now = Instant.parse("2026-12-01T12:00:00Z")
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val temple = Temple(40L, Faction.CHAOS, 4, Vec3L(100, 200, 30), 5L, Instant.EPOCH, Instant.EPOCH, standing = true)

  private val npcs = TempleNpcs(
    temples,
    bestias = mockk { every { byIdentifier(any()) } returns mockk { every { id } returns PRIEST_SPECIES } },
    spawner = mockk<BestiaEntitySpawner> {
      every { spawnMob(world, any(), any(), persistent = false) } answers {
        world.createEntity { id -> add(id, Position.fromVec3(arg<Vec3L>(2))) }
      }
    },
    config = FactionConfig(temples = FactionConfig.Temples(npcReturnMinutes = 60)),
    clock = object : Clock() {
      override fun instant() = now
      override fun getZone(): ZoneId = ZoneId.of("UTC")
      override fun withZone(zone: ZoneId?) = this
    },
  )

  init {
    temples.put(temple)
  }

  @Test
  fun `a standing temple's priest serves its Order beside it`() {
    npcs.raise(world, temple)

    val priest = priests().single()
    assertEquals(TempleNpc(40L, TempleNpc.Role.PRIEST), world.get(priest, TempleNpc::class))
    assertEquals(FactionOwned(Faction.CHAOS), world.get(priest, FactionOwned::class))
    assertTrue(world.has(priest, OrderNpc::class))
    assertEquals(ScriptComponent("PriestScript"), world.get(priest, ScriptComponent::class))
    assertEquals(Vec3L(106, 198, 30), world.get(priest, Position::class)!!.toVec3L())
  }

  @Test
  fun `a quartermaster keeps the Order's stores beside the priest`() {
    npcs.raise(world, temple)

    var quartermaster: EntityId? = null
    world.each(TempleNpc::class) { id, npc -> if (npc.role == TempleNpc.Role.QUARTERMASTER) quartermaster = id }
    assertEquals(ScriptComponent("QuartermasterScript"), world.get(quartermaster!!, ScriptComponent::class))
  }

  @Test
  fun `a killed priest comes back an hour later`() {
    npcs.raise(world, temple)
    val fallen = priests().single()
    world.add(fallen, Dead())
    world.destroy(fallen)

    npcs.watch(world)
    now = now.plusSeconds(59 * 60)
    npcs.watch(world)
    assertTrue(priests().isEmpty())

    now = now.plusSeconds(60)
    npcs.watch(world)
    assertEquals(1, priests().size)
  }

  @Test
  fun `the priest leaves when the temple is razed, and nobody comes back`() {
    npcs.raise(world, temple)

    npcs.dismiss(world, 40L)
    now = now.plusSeconds(2 * 3600)
    npcs.watch(world)

    assertTrue(priests().isEmpty())
  }

  private fun priests(): List<EntityId> {
    val found = ArrayList<EntityId>()
    world.each(TempleNpc::class) { id, npc -> if (npc.role == TempleNpc.Role.PRIEST) found.add(id) }

    return found
  }

  private companion object {
    const val PRIEST_SPECIES = 127L
  }
}
