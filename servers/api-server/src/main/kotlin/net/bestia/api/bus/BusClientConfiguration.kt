package net.bestia.api.bus

import net.bestia.bus.valkey.ValkeyNodeBoard
import net.bestia.bus.NodeChoice
import net.bestia.bus.NodeBoard
import io.lettuce.core.ClientOptions
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisURI
import io.lettuce.core.SocketOptions
import io.micrometer.core.instrument.binder.MeterBinder
import net.bestia.api.metrics.BusClientMeters
import net.bestia.bus.AppPresence
import net.bestia.bus.BusKeys
import net.bestia.bus.Directory
import net.bestia.bus.LoginBus
import net.bestia.bus.WorldRebirth
import net.bestia.bus.contract.ZoneEvent
import net.bestia.bus.valkey.ValkeyAppPresence
import net.bestia.bus.valkey.ValkeyDirectory
import net.bestia.bus.valkey.ValkeyLoginBus
import net.bestia.bus.valkey.ValkeyNodeBus
import net.bestia.bus.valkey.ValkeyStreamReader
import net.bestia.bus.valkey.ValkeyWorldRebirth
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/** The api-server's end of the bus, as the `api` user of the zone's Valkey. */
@Configuration
class BusClientConfiguration(private val properties: BusClientProperties) {

  @Bean(destroyMethod = "shutdown")
  fun busClient(): RedisClient {
    val timeout = Duration.ofMillis(properties.commandTimeoutMillis)
    val uri = RedisURI.Builder.redis(properties.host, properties.port)
      .withAuthentication(properties.username, properties.password.toCharArray())
      .withTimeout(timeout)
      .build()

    return RedisClient.create(uri).apply {
      options = ClientOptions.builder().socketOptions(SocketOptions.builder().connectTimeout(timeout).build()).build()
    }
  }

  @Bean(destroyMethod = "close")
  fun busDirectory(busClient: RedisClient): Directory {
    return ValkeyDirectory(busClient)
  }

  @Bean(destroyMethod = "close")
  fun nodeBoard(busClient: RedisClient): ValkeyNodeBoard {
    return ValkeyNodeBoard(busClient)
  }

  @Bean(destroyMethod = "close")
  fun appPresence(busClient: RedisClient): AppPresence {
    return ValkeyAppPresence(busClient)
  }

  @Bean(destroyMethod = "close")
  fun worldRebirth(busClient: RedisClient): WorldRebirth {
    return ValkeyWorldRebirth(busClient)
  }

  @Bean(destroyMethod = "close")
  fun nodeBus(busClient: RedisClient, busDirectory: Directory, nodeBoard: NodeBoard): ValkeyNodeBus {
    val choice = NodeChoice(nodeBoard, properties.defaultNode)

    return ValkeyNodeBus(busClient, busDirectory, properties.defaultNode, properties.instanceId, choice)
  }

  @Bean(destroyMethod = "close")
  fun loginBus(busClient: RedisClient): LoginBus {
    return ValkeyLoginBus(busClient, properties.instanceId)
  }

  @Bean(destroyMethod = "close")
  fun eventReader(busClient: RedisClient): ValkeyStreamReader<ZoneEvent> {
    return ValkeyStreamReader(busClient, BusKeys.EVENTS, ZoneEvent::class.java)
  }

  @Bean
  fun busClientMeters(nodeBus: ValkeyNodeBus, eventReader: ValkeyStreamReader<ZoneEvent>): MeterBinder {
    return BusClientMeters(nodeBus, eventReader)
  }
}
