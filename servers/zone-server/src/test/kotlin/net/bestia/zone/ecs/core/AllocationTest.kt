package net.bestia.zone.ecs.core

import com.sun.management.ThreadMXBean
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.management.ManagementFactory

/**
 * Every system reads components every tick, so garbage per read adds up. It is easy to bring back unseen: one
 * capturing lambda is enough.
 */
class AllocationTest {

  private class Marker(var value: Int = 0) : Component

  private val world = testWorld()
  private val id = world.createEntity { id -> add(id, Marker()) }
  private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

  @Test
  fun `reading a component makes no garbage`() {
    val type = Marker::class

    val bytesPerRead = bytesPer(READS) {
      repeat(READS) { world.get(id, type)!!.value++ }
    }

    assertTrue(bytesPerRead < 1.0) { "world.get allocates $bytesPerRead bytes" }
  }

  private inline fun bytesPer(count: Int, block: () -> Unit): Double {
    // Once unmeasured, for what classes allocate while they load.
    block()
    val before = threads.currentThreadAllocatedBytes
    block()
    return (threads.currentThreadAllocatedBytes - before).toDouble() / count
  }

  private companion object {
    const val READS = 10_000
  }
}
