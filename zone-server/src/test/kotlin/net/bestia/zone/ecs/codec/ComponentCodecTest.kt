package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.DirtyFlag
import net.bestia.zone.geometry.Vec3L
import org.apache.fory.Fory
import java.awt.Point
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ComponentCodecTest {

  enum class Mood { CALM, ANGRY }

  sealed interface Order {
    data class Guard(val at: Vec3L) : Order
    data object Rest : Order
  }

  data object Marker : Component

  class Everything(val name: String, private var hidden: Int) : Component {
    val dirtyFlag = DirtyFlag()
    var mood: Mood? = Mood.ANGRY
    var since: Instant = Instant.ofEpochSecond(5, 7)
    var order: Order = Order.Guard(Vec3L(1, 2, 3))
    val seen = HashMap<Long, List<Vec3L>>()
    val queue = ArrayDeque<Order>()
    var weights = floatArrayOf(1f, 2.5f)
    var nothing: String? = null

    fun hidden(): Int {
      return hidden
    }
  }

  class HoldsAThread(val worker: Thread) : Component

  class HoldsAPoint(val at: Point) : Component

  @Test
  fun `a component comes back with all of its state, private fields included`() {
    val original = Everything("rock", hidden = 42).also {
      it.seen[7L] = listOf(Vec3L(4, 5, 6))
      it.queue.add(Order.Rest)
      it.queue.add(Order.Guard(Vec3L(9, 9, 9)))
    }

    val copy = ComponentCodec.decode(ComponentCodec.encode(original)) as Everything

    assertNotSame(original, copy)
    assertEquals("rock", copy.name)
    assertEquals(42, copy.hidden())
    assertEquals(Mood.ANGRY, copy.mood)
    assertEquals(Instant.ofEpochSecond(5, 7), copy.since)
    assertEquals(Order.Guard(Vec3L(1, 2, 3)), copy.order)
    assertEquals(mapOf(7L to listOf(Vec3L(4, 5, 6))), copy.seen)
    assertEquals(listOf(Order.Rest, Order.Guard(Vec3L(9, 9, 9))), copy.queue.toList())
    assertContentEquals(floatArrayOf(1f, 2.5f), copy.weights)
    assertEquals(null, copy.nothing)
  }

  @Test
  fun `the copy starts dirty, whatever the original was`() {
    val original = Everything("rock", hidden = 1).also { it.dirtyFlag.clear() }

    val copy = ComponentCodec.decode(ComponentCodec.encode(original)) as Everything

    assertTrue(copy.dirtyFlag.isSet)
    assertNotSame(original.dirtyFlag, copy.dirtyFlag)
  }

  @Test
  fun `an object stays the one object`() {
    assertSame(Marker, ComponentCodec.decode(ComponentCodec.encode(Marker)))
    val copy = ComponentCodec.decode(ComponentCodec.encode(Everything("rock", 1).also { it.order = Order.Rest })) as Everything
    assertSame(Order.Rest, copy.order)
  }

  @Test
  fun `a value that means nothing on another node is refused, and the check says so beforehand`() {
    assertFailsWith<IllegalArgumentException> { ComponentCodec.encode(HoldsAThread(Thread.currentThread())) }

    assertEquals(listOf("HoldsAThread.worker: java.lang.Thread is not carried between nodes"), HandoverCheck.problemsOf(HoldsAThread::class.java))
    assertEquals(emptyList(), HandoverCheck.problemsOf(Everything::class.java))
  }

  @Test
  fun `bytes from another node that name a refused class are refused here too`() {
    val unchecked = Fory.builder().withXlang(false).withRefTracking(true).requireClassRegistration(false).build()
    val bytes = unchecked.serialize(HoldsAPoint(Point(1, 2)))

    val refused = assertFailsWith<IllegalArgumentException> { ComponentCodec.decode(bytes) }
    assertTrue("java.awt.Point" in refused.message.orEmpty(), "refused for its class: ${refused.message}")
  }
}
