package net.bestia.zone.master.bestia

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.message.AccountTaskExecutor
import org.springframework.stereotype.Component
import java.nio.ByteBuffer

/** Another node changed the bestias of a master that is played here, for one a trap of the player caught there. */
@Component
class OwnedBestiasChangedReceiver(
  private val publisher: OwnedBestiasPublisher,
  private val inbox: AccountTaskExecutor,
) : LinkReceiver {

  override val topic = LinkTopic.OWNED_BESTIAS_CHANGED

  override fun receive(from: LinkPeer, payload: ByteArray) {
    val accountId = ByteBuffer.wrap(payload).long

    // The list reads the database and asks the other nodes, which a link thread must not wait for.
    inbox.onIo(accountId) { publisher.publishHere(accountId) }
  }
}
