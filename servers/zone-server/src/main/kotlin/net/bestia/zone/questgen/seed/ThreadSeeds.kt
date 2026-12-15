package net.bestia.zone.questgen.seed

import net.bestia.worldgen.core.ThreadKind
import net.bestia.zone.chronicle.LivingChronicle
import org.springframework.stereotype.Component

/**
 * The stories the history left open, and the ones play opened since: lost artifacts, world bosses at large and oaths
 * of vengeance, old houses without an heir and hunted cults.
 */
@Component
class ThreadSeeds(private val chronicle: LivingChronicle) : QuestSeedSource {

  override fun seeds(): List<QuestSeed> {
    return chronicle.openThreads().mapNotNull { thread ->
      val kind = SEED_KINDS[thread.kind] ?: return@mapNotNull null
      QuestSeed(kind, thread.actors.first(), thread.actors.drop(1), QuestSeed.Uniqueness.UNIQUE)
    }
  }

  private companion object {
    val SEED_KINDS = mapOf(
      ThreadKind.ARTIFACT_LOST to QuestSeed.Kind.LOST_RELIC,
      ThreadKind.BOSS_AT_LARGE to QuestSeed.Kind.SLAY_BOSS,
      ThreadKind.VENGEANCE_UNFULFILLED to QuestSeed.Kind.VENGEANCE,
      ThreadKind.HOUSE_WITHOUT_HEIR to QuestSeed.Kind.HOUSE_CLAIM,
      ThreadKind.CULT_PERSECUTED to QuestSeed.Kind.CULT,
    )
  }
}
