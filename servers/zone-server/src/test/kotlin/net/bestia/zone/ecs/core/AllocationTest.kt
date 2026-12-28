package net.bestia.zone.ecs.core

import com.sun.management.ThreadMXBean
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.management.ManagementFactory

/**
 * Every system reads components and walks queries every tick, so garbage per read or per entity adds up. It is easy
 * to bring back unseen: one capturing lambda, or one function object that takes an entity id, is enough.
 */
class AllocationTest {

  private class Marker(var value: Int = 0) : Component

  private val world = testWorld()
  private val ids = List(ENTITIES) { world.createEntity { id -> add(id, Marker()) } }
  private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

  @Test
  fun `reading a component makes no garbage`() {
    val id = ids.first()
    val type = Marker::class

    val bytesPerRead = bytesPer(READS) {
      repeat(READS) { world.get(id, type)!!.value++ }
    }

    assertTrue(bytesPerRead < 1.0) { "world.get allocates $bytesPerRead bytes" }
  }

  @Test
  fun `a query makes no garbage per entity`() {
    var sum = 0L

    val bytesPerEntity = bytesPer(ENTITIES) {
      world.query(Marker::class).each { id -> sum += id + get<Marker>().value }
    }

    assertTrue(bytesPerEntity < 1.0) { "Query.each allocates $bytesPerEntity bytes per entity" }
  }

  private inline fun bytesPer(count: Int, block: () -> Unit): Double {
    // Once unmeasured, for what classes allocate while they load.
    block()
    val before = threads.currentThreadAllocatedBytes
    block()
    return (threads.currentThreadAllocatedBytes - before).toDouble() / count
  }

  private companion object {
    const val ENTITIES = 5_000
    const val READS = 10_000
  }
}
