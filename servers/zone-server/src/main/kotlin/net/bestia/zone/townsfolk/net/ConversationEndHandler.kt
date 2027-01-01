package net.bestia.zone.townsfolk.net

import net.bestia.protocol.EnvelopeProto.Envelope.MessageCase
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.message.TickMessageHandler
import net.bestia.zone.message.decoder
import org.springframework.stereotype.Component
import net.bestia.zone.townsfolk.conversation.TalkService

/** Lets whoever the player talked to go about their day again. */
@Component
class ConversationEndHandler(
  private val connectionInfoService: ConnectionInfoService,
  private val talk: TalkService,
) : TickMessageHandler<ConversationEndCMSG> {

  override val wire = decoder(MessageCase.CONVERSATION_END) { accountId, envelope ->
    ConversationEndCMSG.fromBnet(accountId, envelope.conversationEnd)
  }

  override fun handle(world: World, msg: ConversationEndCMSG): Boolean {
    talk.end(connectionInfoService.getActiveEntityId(msg.playerId), msg.targetEntityId)

    return true
  }
}
