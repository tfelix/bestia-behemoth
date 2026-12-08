package net.bestia.loadtest

import kotlin.test.Test
import kotlin.test.assertEquals

class ZoneMetricsTest {

  private val metrics = ZoneMetrics.parse(
    """
    # HELP zone_tick_duration_seconds Time one tick took
    zone_tick_duration_seconds_bucket{application="zone-server",part="total",shard="1",le="0.025"} 90
    zone_tick_duration_seconds_bucket{application="zone-server",part="total",shard="1",le="0.05"} 97
    zone_tick_duration_seconds_bucket{application="zone-server",part="systems",shard="1",le="0.05"} 99
    zone_tick_duration_seconds_count{application="zone-server",part="total",shard="1"} 100
    jvm_memory_used_bytes{area="heap",id="G1 Eden Space"} 1.5E7
    jvm_memory_used_bytes{area="heap",id="G1 Old Gen"} 2.5E7
    jvm_memory_used_bytes{area="nonheap",id="Metaspace"} 9.0E7
    zone_entities{application="zone-server",shard="1"} 28800.0
    """.trimIndent()
  )

  @Test
  fun `series with the asked labels are summed`() {
    assertEquals(4.0e7, metrics.sum("jvm_memory_used_bytes", "area" to "heap"))
    assertEquals(28800.0, metrics.sum("zone_entities"))
  }

  @Test
  fun `a missing series counts as zero`() {
    assertEquals(0.0, metrics.sum("zone_tick_dropped_steps_total"))
  }

  @Test
  fun `a bucket is found by its upper bound and labels`() {
    assertEquals(97.0, metrics.bucket("zone_tick_duration_seconds", 0.05, "part" to "total"))
  }
}
