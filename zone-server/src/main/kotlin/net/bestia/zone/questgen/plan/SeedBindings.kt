package net.bestia.zone.questgen.plan

import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg

/** Finds what the steps of one story of the history point at. [GeneratedQuestWorld] asks it for its [kinds]. */
interface SeedBindings {

  val kinds: Set<QuestSeed.Kind>

  fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding>

  fun argsOf(seed: QuestSeed): Map<String, TextArg>
}
