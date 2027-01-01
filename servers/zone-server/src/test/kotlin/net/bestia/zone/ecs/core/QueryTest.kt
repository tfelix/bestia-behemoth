package net.bestia.zone.ecs.core

import kotlin.test.assertFalse
import net.bestia.zone.util.EntityId

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class QueryTest {

  private class QPosition(var x: Float = 0f) : Component
  private class QVelocity(var dx: Float = 0f) : Component
  private class QHealth(var value: Int = 100) : Component
  private class QFlag(var tag: Int = 0) : Component

  @Test
  fun `query joins across four component stores`() {
    val world = testWorld()
    val fullEntities = mutableSetOf<EntityId>()

    repeat(200) { i ->
      val e = world.createEntity { }
      world.add(e, QPosition(i.toFloat()))
      if (i % 2 == 0) world.add(e, QVelocity(1f))
      if (i % 3 == 0) world.add(e, QHealth(100))
      if (i % 5 == 0) world.add(e, QFlag(i))

      if (i % 2 == 0 && i % 3 == 0 && i % 5 == 0) fullEntities.add(e)
    }

    val visited = mutableListOf<EntityId>()
    world.query(QPosition::class, QVelocity::class, QHealth::class, QFlag::class).each { id ->
      visited.add(id)
    }

    assertEquals(fullEntities, visited.toSet())
    assertEquals(fullEntities.size, visited.size)
  }

  @Test
  fun `a query among some ids visits those of them that match, in their order`() {
    val world = testWorld()
    val first = world.createEntity { id -> add(id, QPosition(1f)) }
    val left = world.createEntity { id -> add(id, QPosition(2f)) }
    val ghost = world.createEntity { id ->
      add(id, QPosition(3f))
      add(id, Ghost(ownerNodeId = 2))
    }
    val without = world.createEntity { id -> add(id, QHealth()) }
    val last = world.createEntity { id -> add(id, QPosition(4f)) }
    val gone = world.createEntity { id -> add(id, QPosition(5f)) }
    world.destroy(gone)
    val ids = EntityIds().apply { listOf(last, ghost, without, gone, first).forEach { add(it) } }

    val visited = world.query(QPosition::class).among(ids).map { it to get<QPosition>().x }

    assertEquals(listOf(last to 4f, first to 1f), visited)
    assertFalse(left in visited.map { it.first })
  }

  @Test
  fun `a list of ids grows and can be filled anew`() {
    val ids = EntityIds()
    (0L until 1_000L).forEach { ids.add(it) }
    assertEquals((0L until 1_000L).toList(), (0 until ids.size).map { ids[it] })

    ids.clear()
    ids.add(7L)

    assertEquals(1, ids.size)
    assertEquals(7L, ids[0])
    assertThrows(IllegalStateException::class.java) { ids[1] }
  }

  @Test
  fun `a ghost is in no query and no each, unless it is asked for`() {
    val world = testWorld()
    val own = world.createEntity { id -> add(id, QPosition()) }
    val ghost = world.createEntity { id ->
      add(id, QPosition())
      add(id, Ghost(ownerNodeId = 2))
    }

    val visited = mutableListOf<EntityId>()
    world.each(QPosition::class) { id, _ -> visited += id }

    assertEquals(listOf(own), world.query(QPosition::class).map { it })
    assertEquals(listOf(own), visited)
    assertEquals(setOf(own, ghost), world.queryWithGhosts(QPosition::class).map { it }.toSet())
    assertEquals(listOf(ghost), world.query(Ghost::class).map { it })
    assertTrue(world.isGhost(ghost))
    assertFalse(world.isGhost(own))
  }

  @Test
  fun `destroying a ghost only takes it out of this world`() {
    val world = testWorld()
    val ghost = world.createEntity { id -> add(id, Ghost(ownerNodeId = 2)) }
    val own = world.createEntity { }
    val departures = mutableListOf<Pair<EntityId, Departure>>()
    world.onDeparture { id, departure -> departures += id to departure }

    world.destroy(ghost)
    world.destroy(own)

    assertEquals(listOf(ghost to Departure.EVICTED, own to Departure.DESTROYED), departures)
  }

  @Test
  fun `without leaves out every entity that has one of the excluded components`() {
    val world = testWorld()
    val plain = world.createEntity { id -> add(id, QPosition()) }
    world.createEntity { id ->
      add(id, QPosition())
      add(id, QFlag())
    }
    world.createEntity { id ->
      add(id, QPosition())
      add(id, QHealth())
    }

    val visited = world.query(QPosition::class).without(QFlag::class, QHealth::class).map { id -> id }

    assertEquals(listOf(plain), visited)
  }

  @Test
  fun `Row get for a type outside the query throws`() {
    val world = testWorld()
    val e = world.createEntity { }
    world.add(e, QPosition(1f))

    val ex = assertThrows(IllegalStateException::class.java) {
      world.query(QPosition::class).each {
        get<QVelocity>()
      }
    }
    assertTrue(ex.message!!.contains("QVelocity"))
  }

  @Test
  fun `map returns one value per joined entity`() {
    val world = testWorld()
    repeat(10) { i ->
      val e = world.createEntity { }
      world.add(e, QPosition(i.toFloat()))
      if (i % 2 == 0) world.add(e, QHealth(i))
    }

    val healths = world.query(QPosition::class, QHealth::class).map { get<QHealth>().value }

    assertEquals(listOf(0, 2, 4, 6, 8), healths.sorted())
  }

  @Test
  fun `map inside a tick leaves out an entity that throws`() {
    var bad = -1L
    var mapped = emptyList<EntityId>()
    val system = object : System {
      override val phase = Phase.UPKEEP
      override val reads = setOf(QHealth::class)

      override fun update(world: World, deltaTime: Float) {
        mapped = world.query(QHealth::class).map { id ->
          if (id == bad) error("bad entity")
          id
        }
      }
    }
    val world = testWorld(systems = listOf(system))
    val first = world.createEntity { }.also { world.add(it, QHealth()) }
    bad = world.createEntity { }.also { world.add(it, QHealth()) }
    val last = world.createEntity { }.also { world.add(it, QHealth()) }

    world.tick(0.05f)

    assertEquals(listOf(first, last), mapped)
  }
}
