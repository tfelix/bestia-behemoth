package net.bestia.zone.wanderer.ecs

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.wanderer.WandererCharacter
import net.bestia.zone.wanderer.WandererConfig
import net.bestia.zone.wanderer.WandererFixture
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.EventGround
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WandererBodiesTest {

  private val world = testWorld()
  private val fixture = WandererFixture().also { it.standIn(it.townA) }
  private var isDryLand = true
  private val ground = mockk<EventGround> {
    every { grounded(any(), any()) } answers {
      if (isDryLand) Vec3L(firstArg<Double>().toLong(), secondArg<Double>().toLong(), 0) else null
    }
  }
  private val spawner = mockk<WandererSpawner> {
    every { spawn(any(), any(), any(), any()) } answers {
      val character = thirdArg<WandererCharacter>()
      val at = arg<Vec3L>(3)
      world.createEntity { id ->
        add(id, Wanderer("band", character.id))
        add(id, Position.fromVec3(at))
      }
    }
  }
  private val worldService = mockk<WorldService> {
    every { config } returns mockk { every { voxelSize } returns 1.0 }
    every { isLoaded } returns true
  }
  private val sut = WandererBodies(
    fixture.catalogue, fixture.companies, spawner, ground, { true }, worldService, fixture.clock,
    WandererConfig(activationRadiusTiles = 100),
  )

  @Test
  fun `nobody has a body while nobody is near`() {
    player(5_000)
    sut.update(world, STEP)

    assertTrue(bodies().isEmpty())
  }

  @Test
  fun `the whole company stands together once a player comes, each only once`() {
    player(50)
    repeat(3) { sut.update(world, STEP) }

    assertEquals(setOf("singer", "drummer"), bodies().keys)
    assertEquals(2, count())
    assertEquals(2, bodies().values.map { positionOf(it) }.toSet().size)
  }

  @Test
  fun `the bodies go when the player does`() {
    val player = player(50)
    sut.update(world, STEP)
    world.destroy(player)
    sut.update(world, STEP)

    assertEquals(0, count())
  }

  @Test
  fun `over water nobody appears until there is ground again`() {
    player(50)
    isDryLand = false
    sut.update(world, STEP)
    assertEquals(0, count())

    isDryLand = true
    sut.update(world, STEP)
    assertEquals(2, count())
  }

  @Test
  fun `after a death the others stay as long as they are seen, and are then gone for good`() {
    val player = player(50)
    sut.update(world, STEP)
    world.destroy(bodies().getValue("singer"))
    fixture.companies.brokeUp("band", "singer", GroundRoute.Point(0, 0))

    repeat(3) { sut.update(world, STEP) }
    assertEquals(setOf("drummer"), bodies().keys)

    world.destroy(player)
    sut.update(world, STEP)
    player(50)
    sut.update(world, STEP)
    assertEquals(0, count())
  }

  @Test
  fun `somebody the cold killed is back once nobody was near`() {
    val player = player(50)
    sut.update(world, STEP)
    world.destroy(bodies().getValue("singer"))

    repeat(3) { sut.update(world, STEP) }
    assertEquals(setOf("drummer"), bodies().keys)

    world.destroy(player)
    sut.update(world, STEP)
    player(50)
    sut.update(world, STEP)
    assertEquals(setOf("singer", "drummer"), bodies().keys)
  }

  @Test
  fun `a company put down elsewhere does not leave its old bodies standing`() {
    player(50)
    player(5_000)
    sut.update(world, STEP)

    fixture.companies.change("band") {
      it.x = 5_000
      true
    }
    repeat(2) { sut.update(world, STEP) }

    assertEquals(2, count())
    assertTrue(bodies().values.all { positionOf(it).x > 4_900 })
  }

  private fun player(x: Long): EntityId {
    return world.createEntity { id ->
      add(id, Position(x, 0, 0))
      add(id, ActivePlayer)
    }
  }

  private fun bodies(): Map<String, EntityId> {
    val bodies = HashMap<String, EntityId>()
    world.each(Wanderer::class) { id, wanderer -> bodies[wanderer.characterId] = id }
    return bodies
  }

  private fun count(): Int {
    var count = 0
    world.each(Wanderer::class) { _, _ -> count++ }
    return count
  }

  private fun positionOf(id: EntityId): Vec3L {
    return world.get(id, Position::class)!!.toVec3L()
  }

  private companion object {
    const val STEP = 0.5f
  }
}
