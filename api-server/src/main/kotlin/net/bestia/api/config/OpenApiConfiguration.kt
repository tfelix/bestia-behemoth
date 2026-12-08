package net.bestia.api.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * The head of the OpenAPI document at `/v1/companion/openapi.json`, which companion-app generates its types from and
 * the docs render as the api-server's REST API.
 */
@Configuration
class OpenApiConfiguration {

  @Bean
  fun openApi(): OpenAPI {
    return OpenAPI().info(
      Info()
        .title("Bestia api-server")
        .description("The companion app's REST API, and the map tiles and guild emblems the game client loads.")
        .version("v1"),
    )
  }
}
