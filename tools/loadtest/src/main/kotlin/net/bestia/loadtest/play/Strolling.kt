package net.bestia.loadtest.play

import net.bestia.protocol.ChatCmsgProto.Mode
import net.bestia.protocol.Vec3OuterClass.Vec3
import java.util.concurrent.ThreadLocalRandom

/** Walks around the town and says something now and then. */
class Strolling(
  private val avatar: Avatar,
  private val town: Vec3,
  private val radius: Long,
  private val counters: ActivityCounters
) : Activity {

  override fun act() {
    avatar.strollAround(town, radius)
    if (ThreadLocalRandom.current().nextInt(100) < CHAT_PERCENT) {
      avatar.say(LINES.random(), Mode.PUBLIC)
      counters.count("stroll: chat lines")
    }
  }

  private companion object {
    const val CHAT_PERCENT = 20
    val LINES = listOf("Hello!", "Selling bread, cheap.", "Anybody up for a hunt?", "Where is the smith?", "Nice weather today.")
  }
}
