package net.bestia.zone.gamelog

import org.springframework.jdbc.datasource.DriverManagerDataSource

/** H2, or the empty MariaDB `GAME_LOG_TEST_URL` names: partitions and some of the SQL only prove themselves there. */
object GameLogTestDatabase {

  fun open(name: String): DriverManagerDataSource {
    val url = System.getenv("GAME_LOG_TEST_URL") ?: "jdbc:h2:mem:$name;MODE=MariaDB;DB_CLOSE_DELAY=-1"
    return DriverManagerDataSource(url, "sa", "")
  }
}
