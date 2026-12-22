package net.bestia.zone.master.bestia

import net.bestia.zone.account.persistence.PlayerBestia
import net.bestia.zone.battle.status.IndividualValues
import net.bestia.zone.battle.status.IvStat
import net.bestia.zone.bestia.BestiaOrigin
import net.bestia.zone.bestia.IvGrade
import net.bestia.zone.bestia.Sex
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.persistence.afterCommit
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Creates a player bestia in the database and puts it into the world, unless it went into storage.
 */
@Component
class PlayerBestiaCreateOperation(
  private val playerBestiaFactory: PlayerBestiaFactory,
  private val playerBestiaEntitySpawner: PlayerBestiaEntitySpawner,
  private val gameLog: GameLog = GameLog.SILENT,
) {

  class PlayerBestiaCreateData(
    val bestiaIdentifier: String,
    val spawnPosition: Vec3L,
    val level: Int = 1,
    /** Hatched from an egg: what it was bred with. Null rolls them, as for a caught bestia. */
    val sex: Sex? = null,
    val individualValues: IndividualValues? = null,
    val inheritedAttacks: Map<Long, Int> = emptyMap(),
    val origin: BestiaOrigin = BestiaOrigin.CAUGHT,
    /** See [PlayerBestiaFactory.PlayerBestiaCreateData.originMasterName]. */
    val originMasterName: String? = null,
  )

  /**
   * One transaction spanning both halves, so the freshly created [net.bestia.zone.account.persistence.PlayerBestia] is still attached when
   * the spawner walks its bestia template, container slots and learned skills.
   */
  @Transactional
  fun createAndSpawn(
    masterId: Long,
    playerBestiaCreateData: PlayerBestiaCreateData,
  ): PlayerBestia {
    val pb = playerBestiaFactory.create(
      masterId = masterId,
      playerBestiaCreateData = PlayerBestiaFactory.PlayerBestiaCreateData(
        bestiaIdentifier = playerBestiaCreateData.bestiaIdentifier,
        spawnPosition = playerBestiaCreateData.spawnPosition,
        level = playerBestiaCreateData.level,
        sex = playerBestiaCreateData.sex,
        individualValues = playerBestiaCreateData.individualValues,
        inheritedAttacks = playerBestiaCreateData.inheritedAttacks,
        origin = playerBestiaCreateData.origin,
        originMasterName = playerBestiaCreateData.originMasterName,
      )
    )

    if (!pb.isStored) {
      playerBestiaEntitySpawner.spawnPlayerBestia(pb)
    }
    if (IvStat.entries.all { IvGrade.of(pb.individualValues[it]) == IvGrade.PERFECT }) {
      val perfect = GameEvent(GameEventKind.PERFECT_BESTIA, masterId, subject = "${pb.bestia.id}")
      afterCommit { gameLog.record(perfect) }
    }

    return pb
  }
}