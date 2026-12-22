package net.bestia.zone.master.net

import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.message.SlowIoMessageHandler
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import net.bestia.zone.master.MasterCreateException
import net.bestia.zone.master.MasterCreatedSMSG
import net.bestia.zone.master.MasterErrorSMSG
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.master.bestia.GmBestiaGrant

@Component
class CreateMasterHandler(
  private val masterFactory: MasterFactory,
  private val gmBestiaGrant: GmBestiaGrant,
  private val outMessageProcessor: OutMessageProcessor
) : SlowIoMessageHandler<CreateMasterCMSG> {
  override val wire = decoder(MessageCase.CREATE_MASTER) { accountId, envelope ->
    CreateMasterCMSG.fromBnet(accountId, envelope.createMaster)
  }

  /**
   * Safe to report a rejection from inside this transaction only because [MasterCreateOperation] runs the
   * insert in one of its own — see there for what goes wrong when the failing transaction is this one.
   */
  @Transactional
  override fun handle(msg: CreateMasterCMSG): Boolean {
    try {
      // Create MasterCreateData from the message
      val masterCreateData = MasterFactory.CreateMasterData(
        name = msg.name,
        hairColor = msg.hairColor,
        skinColor = msg.skinColor,
        hair = msg.hair,
        face = msg.face,
        body = msg.body,
        spawnPointId = msg.spawnPointId,
        slot = msg.slot,
        effortValues = msg.effortValues
      )

      val master = masterFactory.create(msg.playerId, masterCreateData)
      gmBestiaGrant.grantIfGm(msg.playerId, master.id, master.currentPosition)

      // Only acknowledge the creation. The client re-fetches the master list via GetMaster
      // when it navigates back to the selection screen, so pushing it here would be redundant.
      outMessageProcessor.sendToPlayer(msg.playerId, MasterCreatedSMSG)
    } catch (e: MasterCreateException) {
      outMessageProcessor.sendToPlayer(msg.playerId, MasterErrorSMSG(e.errorCode))
    } catch (_: Exception) {
      outMessageProcessor.sendToPlayer(msg.playerId, MasterErrorSMSG(MasterErrorSMSG.MasterErrorCode.GENERAL_ERROR))
    }

    return true
  }
}
