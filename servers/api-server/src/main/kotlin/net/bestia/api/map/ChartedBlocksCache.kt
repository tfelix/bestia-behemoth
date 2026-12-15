package net.bestia.api.map

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics
import net.bestia.api.bus.ZoneClient
import net.bestia.api.rest.answerOrThrow
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * Where each master has charted, for fogging markers. Asked of the zone once and kept until a
 * [net.bestia.bus.contract.ZoneEvent.ChartsChanged] for that master drops it.
 */
@Component
class ChartedBlocksCache(
  private val zone: ZoneClient,
  registry: MeterRegistry,
) {

  /** Keyed with the account too, so only the zone's own check that the master is the asker's ever lets one in. */
  private data class Key(val accountId: Long, val masterId: Long)

  private val byMaster: Cache<Key, ZoneAnswer.ChartedBlocks> = Caffeine.newBuilder()
    .expireAfterAccess(IDLE)
    .maximumSize(MAX_MASTERS)
    .recordStats()
    .build<Key, ZoneAnswer.ChartedBlocks>()
    .also { CaffeineCacheMetrics.monitor(registry, it, "charted_blocks") }

  /** Throws a 404 when [masterId] is not [accountId]'s, as the zone says. */
  fun of(accountId: Long, masterId: Long): ZoneAnswer.ChartedBlocks {
    return byMaster.get(Key(accountId, masterId)) {
      zone.ask(accountId, ZoneQuery.MapCoverage(masterId)).answerOrThrow<ZoneAnswer.ChartedBlocks>()
    }
  }

  fun forget(masterId: Long) {
    byMaster.asMap().keys.removeIf { it.masterId == masterId }
  }

  private companion object {
    val IDLE: Duration = Duration.ofMinutes(30)
    const val MAX_MASTERS = 20_000L
  }
}
