package net.bestia.zone.cluster.link

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class LinkConfiguration {

  /** A node alone still has a link: it reaches itself and nobody else. */
  @Bean(destroyMethod = "leave")
  fun inMemoryNodeLink(self: LinkSelf, dispatch: LinkDispatch, traffic: LinkTraffic): InMemoryNodeLink {
    return InMemoryNodeLink(InMemoryLinkHub(), self, dispatch, traffic)
  }
}
