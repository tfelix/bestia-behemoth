package net.bestia.login

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.containers.MariaDBContainer
import org.testcontainers.utility.DockerImageName

/**
 * A real MariaDB for the tests rather than an in-memory substitute.
 *
 * Hibernate generates the schema for the engine it finds, so only MariaDB shows the DDL and the column types
 * production gets.
 */
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

  @Bean
  @ServiceConnection
  fun mariaDbContainer(): MariaDBContainer<*> {
    return MariaDBContainer(DockerImageName.parse("mariadb:11.4"))
  }
}
