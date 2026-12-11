package net.bestia.zone.ecs.codec

import net.bestia.zone.ai.core.state.StateKey
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.ecs.core.Component
import kotlin.test.assertNotSame
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.GroundItemIntegrity
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * An entity built by the real spawners is taken apart, evicted and put together again in the same world. What
 * comes back must be, component by component, what left.
 */
@SpringBootTest
@ActiveProfiles("no-socket", "test")
class EntityHandoffToSelfTest {

  @Autowired
  private lateinit var bestiaEntitySpawner: BestiaEntitySpawner

  @Autowired
  private lateinit var lootItemEntitySpawner: LootItemEntitySpawner

  @Autowired
  private lateinit var entityCodec: EntityCodec

  private val world = EcsWorld(idGenerator = SnowflakeEntityIdGenerator(), systems = emptyList())

  @Test
  fun `a wild mob comes back with every carried component as it was`() {
    val mob = bestiaEntitySpawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = Vec3L(11, 22, 3))
    world.modify(mob) { id -> getOrThrow(id, Health::class).current = 3 }

    val image = handOffToSelf(mob)

    assertEquals(emptyList(), image.leftBehind)
    assertEquals(3, world.read { getOrThrow(mob, Health::class).current })
  }

  @Test
  fun `the agent of a mob is built again and remembers what it knew`() {
    val mob = bestiaEntitySpawner.spawnMob(world, bestiaId = BLOB_BESTIA_ID, pos = Vec3L(11, 22, 3))
    val before = world.read { getOrThrow(mob, AiAgent::class) }
    before.memory.set(SEEN_SPOT, Vec3L(1, 2, 3))

    handOffToSelf(mob)

    val after = world.read { getOrThrow(mob, AiAgent::class) }
    assertNotSame(before, after)
    assertEquals(before.profileId, after.profileId)
    assertEquals(before.goals.map { it.name }, after.goals.map { it.name })
    assertEquals(Vec3L(1, 2, 3), after.memory.get(SEEN_SPOT))
    assertFalse(after.hasActivePlan())
  }

  @Test
  fun `a ground item comes back whole`() {
    val item = lootItemEntitySpawner.spawnLootItem(world, itemId = 1L, amount = 3, pos = Vec3L(4, 5, 6))
    world.modify(item) { id -> getOrThrow(id, GroundItemIntegrity::class).lost = 7 }

    val image = handOffToSelf(item)

    assertEquals(emptyList(), image.leftBehind)
  }

  private fun handOffToSelf(id: EntityId): EntityImage {
    val before = carriedBytesOf(id)
    val image = world.read { entityCodec.encode(this, id) }

    world.read { evict(id) }
    assertFalse(world.isAlive(id))
    world.read { entityCodec.decode(this, image) }

    assertTrue(world.isAlive(id))
    val after = carriedBytesOf(id)
    assertEquals(before.keys, after.keys)
    before.forEach { (type, bytes) -> assertContentEquals(bytes, after.getValue(type), "$type changed on the way") }

    return image
  }

  private fun carriedBytesOf(id: EntityId): Map<String, ByteArray> {
    return world.read {
      componentsOf(id).filter { it.isCarriedAsItIs() }.associate { it.javaClass.name to ComponentCodec.encode(it) }
    }
  }

  private fun Component.isCarriedAsItIs(): Boolean {
    return entityCodec.isCarried(javaClass) && !javaClass.isAnnotationPresent(PackedForHandover::class.java)
  }

  private companion object {
    val SEEN_SPOT = StateKey<Vec3L>("handoff-test-spot")

    // Seeded from mob/blob.yml by the mob importer in the test profile.
    const val BLOB_BESTIA_ID = 1L
  }
}
