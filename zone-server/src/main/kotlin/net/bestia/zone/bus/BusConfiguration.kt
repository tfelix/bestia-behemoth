package net.bestia.zone.bus

import net.bestia.bus.WorldRebirth
import net.bestia.bus.valkey.ValkeyWorldRebirth
import io.lettuce.core.RedisClient
import io.lettuce.core.RedisURI
import net.bestia.bus.AppPresence
import net.bestia.bus.Directory
import net.bestia.bus.EventPublisher
import net.bestia.bus.UsedLoginTokens
import net.bestia.bus.valkey.ValkeyUsedLoginTokens
import net.bestia.bus.valkey.ValkeyAppPresence
import net.bestia.bus.NodeBoard
import net.bestia.bus.valkey.ValkeyDirectory
import net.bestia.bus.valkey.ValkeyNodeBoard
import net.bestia.bus.valkey.ValkeyEventPublisher
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@ConditionalOnProperty(prefix = "bus", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class BusConfiguration(private val properties: BusProperties) {

  @Bean(destroyMethod = "shutdown")
  fun busClient(): RedisClient {
    require(properties.host.isNotBlank()) { "bus.host is not set; set bus.enabled=false to run without the bus" }

    val uri = RedisURI.Builder.redis(properties.host, properties.port)
      .withAuthentication(properties.username, properties.password.toCharArray())
      .build()
    return RedisClient.create(uri)
  }

  @Bean(destroyMethod = "close")
  fun busDirectory(busClient: RedisClient): Directory {
    return ValkeyDirectory(busClient)
  }

  @Bean(destroyMethod = "close")
  fun busNodeBoard(busClient: RedisClient): NodeBoard {
    return ValkeyNodeBoard(busClient)
  }

  @Bean(destroyMethod = "close")
  fun busAppPresence(busClient: RedisClient): AppPresence {
    return ValkeyAppPresence(busClient)
  }

  @Bean(destroyMethod = "close")
  fun busWorldRebirth(busClient: RedisClient): WorldRebirth {
    return ValkeyWorldRebirth(busClient)
  }

  @Bean(destroyMethod = "close")
  fun busUsedLoginTokens(busClient: RedisClient): UsedLoginTokens {
    return ValkeyUsedLoginTokens(busClient)
  }

  @Bean(destroyMethod = "close")
  fun busEventPublisher(busClient: RedisClient): EventPublisher {
    return ValkeyEventPublisher(busClient)
  }
}
