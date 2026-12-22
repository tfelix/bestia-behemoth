package net.bestia.zone.gamelog.persistence

import org.springframework.beans.factory.InitializingBean
import org.springframework.jdbc.core.ConnectionCallback
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component

/**
 * The tables of the game log. Not JPA entities: rows are only ever written in batches and read as sums, and on
 * MariaDB the log is split into one partition per day, which Hibernate cannot declare.
 */
@Component
class GameLogSchema(private val jdbc: JdbcTemplate) : InitializingBean {

  /** False on the H2 of the tests, where old rows are deleted one by one. */
  val isPartitioned: Boolean = jdbc.execute(ConnectionCallback { connection ->
    connection.metaData.databaseProductName.equals("MariaDB", ignoreCase = true)
  }) == true

  override fun afterPropertiesSet() {
    jdbc.execute(EVENTS + if (isPartitioned) " PARTITION BY RANGE (TO_DAYS(happened_at)) (PARTITION $REST VALUES LESS THAN MAXVALUE)" else "")
    jdbc.execute("CREATE INDEX IF NOT EXISTS idx_game_event_master ON game_event (master_id, happened_at)")
    jdbc.execute("CREATE INDEX IF NOT EXISTS idx_game_event_instance ON game_event (item_instance_id, happened_at)")
    jdbc.execute("CREATE INDEX IF NOT EXISTS idx_game_event_item ON game_event (item_id, happened_at)")
    jdbc.execute(TALLIES)
    jdbc.execute(HIGHLIGHTS)
  }

  companion object {
    /** The partition that takes the rows of every day without one of its own. */
    const val REST = "p_rest"

    private const val EVENTS = """
      CREATE TABLE IF NOT EXISTS game_event (
        id BIGINT NOT NULL AUTO_INCREMENT,
        happened_at DATETIME(3) NOT NULL,
        world_id BIGINT NOT NULL,
        kind VARCHAR(24) NOT NULL,
        master_id BIGINT NULL,
        other_master_id BIGINT NULL,
        subject VARCHAR(48) NULL,
        item_id BIGINT NULL,
        item_instance_id BIGINT NULL,
        amount BIGINT NOT NULL,
        cause VARCHAR(24) NULL,
        detail VARCHAR(160) NULL,
        x BIGINT NULL,
        y BIGINT NULL,
        z BIGINT NULL,
        PRIMARY KEY (id, happened_at)
      )"""

    private const val TALLIES = """
      CREATE TABLE IF NOT EXISTS world_tally (
        world_id BIGINT NOT NULL,
        kind VARCHAR(24) NOT NULL,
        owner_id BIGINT NOT NULL,
        subject VARCHAR(48) NOT NULL,
        amount BIGINT NOT NULL,
        PRIMARY KEY (world_id, kind, owner_id, subject)
      )"""

    /** `slot` is 0 for the only owner of a highlight, else the owner's id. */
    private const val HIGHLIGHTS = """
      CREATE TABLE IF NOT EXISTS world_highlight (
        world_id BIGINT NOT NULL,
        kind VARCHAR(32) NOT NULL,
        subject VARCHAR(48) NOT NULL,
        slot BIGINT NOT NULL,
        owner_id BIGINT NOT NULL,
        game_day BIGINT NOT NULL,
        ended_game_day BIGINT NULL,
        detail VARCHAR(160) NULL,
        PRIMARY KEY (world_id, kind, subject, slot)
      )"""
  }
}
