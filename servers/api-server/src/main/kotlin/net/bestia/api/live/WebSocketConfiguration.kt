package net.bestia.api.live

import net.bestia.api.auth.WebClientProperties
import org.springframework.context.annotation.Configuration
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry

@Configuration
@EnableWebSocket
class WebSocketConfiguration(
  private val handler: WebClientSocketHandler,
  private val properties: WebClientProperties,
) : WebSocketConfigurer {

  override fun registerWebSocketHandlers(registry: WebSocketHandlerRegistry) {
    registry.addHandler(handler, "/v1/web-client/ws").setAllowedOrigins(*properties.allowedOrigins.toTypedArray())
  }
}
