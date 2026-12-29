package net.bestia.loadtest.play

import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

/** How often the whole fleet did something. Shows that a run really had fights, loot and trades in it. */
class ActivityCounters {

  private val counts = ConcurrentHashMap<String, LongAdder>()

  fun count(what: String) {
    counts.computeIfAbsent(what) { LongAdder() }.increment()
  }

  fun snapshot(): Map<String, Long> {
    return counts.mapValuesTo(TreeMap()) { it.value.sum() }
  }

  companion object {
    fun difference(before: Map<String, Long>, after: Map<String, Long>): Map<String, Long> {
      return after.mapValues { (what, count) -> count - (before[what] ?: 0) }
    }
  }
}
