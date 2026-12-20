package net.bestia.zone.master.bestia

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture

/** Tells another node which bestias of a master this node simulates. */
@Component
class BestiasOfMasterResponder(
  private val world: World,
  private val sightings: BestiaSightings,
) : LinkResponder {

  override val topic = LinkTopic.BESTIAS_OF_MASTER

  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val masterId = ByteBuffer.wrap(payload).long
    val answer = CompletableFuture<ByteArray>()

    world.post {
      try {
        answer.complete(encode(sightings.of(this, masterId)))
      } catch (e: RuntimeException) {
        answer.completeExceptionally(e)
      }
    }

    return answer
  }

  private fun encode(seen: List<BestiaSighting>): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use { out ->
      out.writeInt(seen.size)
      seen.forEach { it.writeTo(out) }
    }

    return bytes.toByteArray()
  }
}
