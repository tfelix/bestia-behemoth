package net.bestia.zone.persistence

import com.zaxxer.hikari.HikariDataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.sql.Connection
import javax.sql.DataSource

@SpringBootTest
@ActiveProfiles("no-socket", "test")
class TransactionIsolationTest {

  @Autowired
  private lateinit var dataSource: DataSource

  /** Asked of the pool, as H2 reads committed rows by default and MariaDB does not. */
  @Test
  fun `the pool asks for read committed instead of the database's default`() {
    assertEquals("TRANSACTION_READ_COMMITTED", dataSource.unwrap(HikariDataSource::class.java).transactionIsolation)
    dataSource.connection.use { assertEquals(Connection.TRANSACTION_READ_COMMITTED, it.transactionIsolation) }
  }
}
