package net.bestia.login.scenario

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.client.TestRestTemplate
import java.nio.file.Files
import java.nio.file.Path

/**
 * Writes the OpenAPI document to `build/openapi/login.json`, which the docs render (bestia-docs
 * `tools/sync_openapi.py`), and checks that it holds the REST API and nothing of the browser's sign-in pages.
 */
class OpenApiDocumentScenario : BaseLoginScenario() {

  @Autowired
  private lateinit var rest: TestRestTemplate

  @Test
  fun `the document covers the REST API and is written for the docs`() {
    val response = rest.getForEntity("/api/v1/openapi.json", String::class.java)
    assertEquals(200, response.statusCode.value())

    val mapper = ObjectMapper()
    val document = mapper.readTree(response.body)
    val paths = document["paths"].fieldNames().asSequence().toList()
    assertTrue(paths.any { it.startsWith("/api/v1/auth/game/") }) { "no game sign-in route in $paths" }
    assertTrue(paths.all { it.startsWith("/api/") }) { "a non-API route in $paths" }

    val out = Path.of("build/openapi/login.json")
    Files.createDirectories(out.parent)
    Files.writeString(out, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(document))
  }
}
