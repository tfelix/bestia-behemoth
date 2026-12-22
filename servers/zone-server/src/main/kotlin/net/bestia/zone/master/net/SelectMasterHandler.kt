package net.bestia.zone.master.net

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.master.MasterOnAnotherNode
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.master.bestia.AwayReportSMSG
import net.bestia.zone.master.bestia.AwayReports
import net.bestia.zone.master.bestia.OwnedBestiaSpawnService
import net.bestia.zone.master.bestia.OwnedBestiasPublisher
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.weather.WeatherPublisher
import net.bestia.zone.item.equip.EquipmentRevalidationService
import net.bestia.zone.message.SlowIoMessageHandler
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.decoder
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import net.bestia.zone.master.MasterEntitySpawner

@Component
class SelectMasterHandler(
  private val masterEntitySpawner: MasterEntitySpawner,
  private val masterOnAnotherNode: MasterOnAnotherNode,
  private val connectionInfoService: ConnectionInfoService,
  private val world: WorldView,
  private val weatherPublisher: WeatherPublisher,
  private val equipmentRevalidationService: EquipmentRevalidationService,
  private val ownedBestiaSpawnService: OwnedBestiaSpawnService,
  private val ownedBestiasPublisher: OwnedBestiasPublisher,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val awayReports: AwayReports,
  private val outMessageProcessor: OutMessageProcessor,
  private val masterRepository: MasterRepository,
) : SlowIoMessageHandler<SelectMasterCMSG> {
  override val wire = decoder(MessageCase.SELECT_MASTER) { accountId, envelope ->
    SelectMasterCMSG(accountId, envelope.selectMaster.masterId)
  }

  override fun handle(msg: SelectMasterCMSG): Boolean {
    // A second master next to the active one would be orphaned in the world: the session tracks only one.
    if (connectionInfoService.hasActiveSession(msg.playerId)) {
      LOG.warn { "Account ${msg.playerId} selected master ${msg.selectedMasterId} while one is already active" }
      return true
    }

    // First, because the client names the master, and the wait below is as long as that master's writes take.
    if (!masterRepository.existsByIdAndAccountId(msg.selectedMasterId, msg.playerId)) {
      LOG.warn { "Account ${msg.playerId} selected master ${msg.selectedMasterId}, which it does not own" }
      return true
    }

    // The row is read below; a logout or a grant for this master may still be on its way to it.
    asyncJobExecutor.awaitPending(msg.selectedMasterId)
    if (masterOnAnotherNode.playThere(msg.playerId, msg.selectedMasterId)) return true
    val masterEntityId = masterEntitySpawner.spawnMaster(msg.playerId, msg.selectedMasterId) ?: return true

    LOG.debug { "Selecting master ${msg.selectedMasterId} with entity id: $masterEntityId for account: ${msg.playerId}" }

    publishWeather(msg.playerId, masterEntityId)

    // The safety net for everything that is not a skill investment: gear that became illegal while its owner
    // was offline, or before the rule that refuses it existed. MasterEntitySpawner replays whatever the
    // container says is worn without consulting EquipmentService, so this is the only thing that re-asks.
    equipmentRevalidationService.revalidate(msg.selectedMasterId, masterEntityId)

    ownedBestiaSpawnService.bringBack(msg.playerId, msg.selectedMasterId)
    // A bestia's spawn replays its container the same way, so its gear needs the same second look.
    connectionInfoService.getOwnedEntitiesByMaster(msg.playerId, msg.selectedMasterId).forEach { bestia ->
      equipmentRevalidationService.revalidate(msg.selectedMasterId, bestia.entityId, bestia.playerBestiaId)
    }
    ownedBestiasPublisher.publish(msg.playerId)
    awayReports.of(msg.selectedMasterId)?.let { outMessageProcessor.sendToPlayer(msg.playerId, AwayReportSMSG(it)) }

    return true
  }

  /**
   * The player's first weather message, sent now rather than on `WeatherSystem`'s next sweep.
   *
   * That sweep runs on `weather.evaluation-seconds` (ten by default), and its dedup map treats a newly seen
   * account as an immediate send - so the delay was never a missing push, only the sweep's scheduling phase.
   * It still meant the client could spend up to ten seconds rendering whatever sky it started with while
   * standing in a blizzard, which is most visible exactly where it matters least to be wrong: the first
   * seconds after entering the world.
   *
   * Published inside one [WorldView.read] scope: the entity is read there, and publishing samples the chunk
   * service's height cache, which belongs to the tick thread.
   *
   * Failure is quiet on purpose. Weather is ambient: a master spawning on a column the chunk service cannot
   * height-sample yet should still finish selecting, and the next sweep will pick it up.
   */
  private fun publishWeather(accountId: Long, masterEntityId: EntityId) {
    val senseSkillId = weatherPublisher.weatherSenseSkillId

    val published = world.read {
      val position = get(masterEntityId, Position::class) ?: return@read false
      val level = senseSkillId?.let { get(masterEntityId, KnownSkills::class)?.levelOf(it) } ?: 0

      weatherPublisher.publish(accountId, position.x, position.y, level)
      true
    }

    if (!published) {
      LOG.warn { "Master entity $masterEntityId has no position; sending no initial weather" }
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
