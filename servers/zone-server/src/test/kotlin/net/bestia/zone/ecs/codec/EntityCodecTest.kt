package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.BringsAlong
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.util.EntityId
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EntityCodecTest {

  data class Plain(val value: Int) : Component

  @NotHandedOver("Built again by whoever needs it.")
  data class Scratch(val value: Int) : Component

  @NotHandedOver("The entity is this.", keepsEntity = true)
  data class Rooted(val value: Int) : Component

  @NotHandedOver("State of a service.")
  class ServiceState

  class HoldsServiceState(val state: ServiceState) : Component

  @PackedForHandover(Int::class)
  class Packed(val doubled: Int) : Component

  data object Unchecked : Component

  class Arriving : Component, BringsAlong {
    override val companion: Component
      get() {
        return Unchecked
      }
  }

  private val halves = object : ComponentPorter<Packed> {
    override val type: KClass<Packed> = Packed::class

    override fun pack(component: Packed): Any {
      return component.doubled / 2
    }

    override fun unpack(world: World, id: EntityId, luggage: Any) {
      world.add(id, Packed((luggage as Int) * 2))
    }
  }

  private val codec = EntityCodec(listOf(halves))
  private val world = testWorld()

  @Test
  fun `a plain component travels, a marked one is left behind, a packed one is built again`() {
    val id = world.createEntity { id ->
      add(id, Plain(1))
      add(id, Scratch(2))
      add(id, Packed(8))
    }

    val image = codec.encode(world, id)
    world.evict(id)
    codec.decode(world, image)

    assertEquals(listOf(Scratch::class.java.name), image.leftBehind)
    assertEquals(Plain(1), world.get(id, Plain::class))
    assertFalse(world.has(id, Scratch::class))
    assertEquals(8, world.getOrThrow(id, Packed::class).doubled)
  }

  @Test
  fun `work done on the old node is not asked for again, open work is`() {
    val done = world.createEntity { id -> add(id, Arriving()) }
    world.remove(done, Unchecked::class)
    val open = world.createEntity { id -> add(id, Arriving()) }

    val images = listOf(done, open).map { codec.encode(world, it) }
    listOf(done, open).forEach { world.evict(it) }
    images.forEach { codec.decode(world, it) }

    assertFalse(world.has(done, Unchecked::class))
    assertTrue(world.has(open, Unchecked::class))
  }

  @Test
  fun `an entity that is nothing without a component of its node stays`() {
    val id = world.createEntity { id -> add(id, Rooted(1)) }

    assertFailsWith<EntityStaysException> { codec.encode(world, id) }
  }

  @Test
  fun `an entity that holds state of a service stays`() {
    val id = world.createEntity { id -> add(id, HoldsServiceState(ServiceState())) }

    assertFailsWith<EntityStaysException> { codec.encode(world, id) }
  }
}
