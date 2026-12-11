package net.bestia.zone.cluster.link

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class LinkConfiguration {

  /** A node alone still has a link: it reaches itself and nobody else. */
  @Bean(destroyMethod = "leave")
  @ConditionalOnProperty("zone.cluster.link.enabled", havingValue = "false", matchIfMissing = true)
  fun inMemoryNodeLink(self: LinkSelf, dispatch: LinkDispatch, traffic: LinkTraffic): InMemoryNodeLink {
    return InMemoryNodeLink(InMemoryLinkHub(), self, dispatch, traffic)
  }
}
