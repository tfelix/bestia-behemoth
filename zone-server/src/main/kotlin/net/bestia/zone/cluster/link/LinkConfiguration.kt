package net.bestia.zone.cluster.link

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class LinkConfiguration {

  /** A hub of its own, so a node alone reaches itself and nobody else. A test hands in one that several nodes share. */
  @Bean
  @ConditionalOnMissingBean
  fun inMemoryLinkHub(): InMemoryLinkHub {
    return InMemoryLinkHub()
  }

  @Bean(destroyMethod = "leave")
  @ConditionalOnProperty("zone.cluster.link.enabled", havingValue = "false", matchIfMissing = true)
  fun inMemoryNodeLink(
    hub: InMemoryLinkHub,
    self: LinkSelf,
    dispatch: LinkDispatch,
    traffic: LinkTraffic,
  ): InMemoryNodeLink {
    return InMemoryNodeLink(hub, self, dispatch, traffic)
  }
}
