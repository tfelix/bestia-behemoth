package net.bestia.login.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * The head of the OpenAPI document at `/api/v1/openapi.json`, which the docs render as the login-server's REST API.
 */
@Configuration
class OpenApiConfiguration {

  @Bean
  fun openApi(): OpenAPI {
    return OpenAPI().info(
      Info()
        .title("Bestia login-server")
        .description("Passkey sign-in, the game client's and the companion app's tokens, and their sessions.")
        .version("v1"),
    )
  }
}
