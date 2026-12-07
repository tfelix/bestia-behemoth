package net.bestia.zone.questgen

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.fact.FactRef
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestArea
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.questgen.plan.QuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.rumour.RumourKind

const val RELIC_ITEM_ID = 900L

/**
 * A plan made by hand: hear of the loss from [giver], then dig. With [home] the master then decides, and may
 * bring the artifact to that town.
 */
fun lostRelicPlan(artifact: Int, giver: WorldTarget, score: Double = 1.0, home: Int? = null, level: Int = 80): QuestPlan {
  val args = mapOf("artifact" to TextArg.Name("Ashbrand"), "town" to TextArg.Name("Dunmere"), "near" to TextArg.Name("Hale")) +
    (home?.let { mapOf("home" to TextArg.Name("Hale")) } ?: emptyMap())

  return QuestPlan(
    seed = QuestSeed(QuestSeed.Kind.LOST_RELIC, Actor(ActorType.ARTIFACT, artifact), uniqueness = QuestSeed.Uniqueness.UNIQUE),
    motif = "lost_relic",
    title = TextRef("QUESTGEN_LOST_RELIC_TITLE", args),
    startsAt = giver,
    suggestedLevel = level,
    steps = listOf(
      QuestPlan.Step(
        "hear_of_loss",
        QuestObjective(ObjectiveKind.TALK, ObjectiveScope.PERSONAL, 1, target = giver, text = TextRef("QUESTGEN_STEP_HEAR_OF_LOSS", args)),
        teaches = listOf(FactRef.event(30)),
      ),
      QuestPlan.Step(
        "dig_relic",
        QuestObjective(
          ObjectiveKind.EXAMINE, ObjectiveScope.PERSONAL, 1, stage = 1, target = WorldTarget.cache(55),
          text = TextRef("QUESTGEN_STEP_DIG_RELIC", args),
        ),
      ),
    ) + returnStepsTo(home, args),
    score = score,
  )
}

/** [lostRelicPlan] with the epitaph of the relic's keeper read between hearing of the loss and the dig. */
fun lostRelicPlanPastGrave(artifact: Int, giver: WorldTarget, keeper: Int): QuestPlan {
  val plan = lostRelicPlan(artifact, giver)
  val epitaph = QuestPlan.Step(
    "read_epitaph",
    QuestObjective(
      ObjectiveKind.EXAMINE, ObjectiveScope.PERSONAL, 1, stage = 1, target = WorldTarget.grave(keeper),
      text = TextRef("QUESTGEN_STEP_READ_EPITAPH", plan.title.args),
    ),
    teaches = listOf(FactRef(FactRef.Subject.FIGURE, keeper.toLong(), FactRef.Aspect.NAME)),
  )
  val dig = plan.steps[1].let { it.copy(objective = it.objective.copy(stage = 2)) }

  return plan.copy(steps = listOf(plan.steps[0], epitaph, dig))
}

private fun returnStepsTo(home: Int?, args: Map<String, TextArg>): List<QuestPlan.Step> {
  if (home == null) {
    return emptyList()
  }

  val choices = listOf(
    QuestObjective.Choice("keep", TextRef("QUESTGEN_CHOICE_KEEP_RELIC", args)),
    QuestObjective.Choice("return", TextRef("QUESTGEN_CHOICE_RETURN_RELIC", args)),
  )

  return listOf(
    QuestPlan.Step(
      "decide",
      QuestObjective(
        ObjectiveKind.DECIDE, ObjectiveScope.PERSONAL, 1, stage = 2, text = TextRef("QUESTGEN_STEP_DECIDE_RELIC", args), choices = choices,
      ),
    ),
    QuestPlan.Step(
      "return_relic",
      QuestObjective(
        ObjectiveKind.BRING, ObjectiveScope.PERSONAL, 1, itemId = RELIC_ITEM_ID, stage = 3, target = WorldTarget.settlement(home),
        text = TextRef("QUESTGEN_STEP_RETURN_RELIC", args), afterChoice = "return",
      ),
    ),
  )
}

/** A plan made by hand: hear the news from the first house of [from], then tell it to anybody in [to]. */
fun carryNewsPlan(from: Int, to: Int, rumourId: Long, giver: WorldTarget = WorldTarget.townsfolk(from.toLong())): QuestPlan {
  val args = mapOf("from" to TextArg.Name("Hale"), "to" to TextArg.Name("Dunmere"))

  return QuestPlan(
    seed = QuestSeed(
      QuestSeed.Kind.NEWS, Actor(ActorType.SETTLEMENT, to), others = listOf(Actor(ActorType.SETTLEMENT, from)),
      uniqueness = QuestSeed.Uniqueness.PERSONAL, news = QuestSeed.News(rumourId, RumourKind.TOWN_FELL),
    ),
    motif = "carry_news",
    title = TextRef("QUESTGEN_CARRY_NEWS_TITLE", args),
    startsAt = giver,
    suggestedLevel = 1,
    steps = listOf(
      QuestPlan.Step(
        "hear_news",
        QuestObjective(ObjectiveKind.TALK, ObjectiveScope.PERSONAL, 1, target = giver, text = TextRef("QUESTGEN_STEP_HEAR_NEWS", args)),
      ),
      QuestPlan.Step(
        "tell_news",
        QuestObjective(
          ObjectiveKind.TALK, ObjectiveScope.PERSONAL, 1, stage = 1, target = WorldTarget.settlement(to),
          text = TextRef("QUESTGEN_STEP_TELL_NEWS", args),
        ),
      ),
    ),
    score = 1.0,
  )
}

/** A family in [town] that wants back what its soldier, number [order] of [site], carried. */
fun heirloomPlan(town: Int, site: Int, order: Int, head: WorldTarget = WorldTarget.townsfolk(town * 100L + order)): QuestPlan {
  val args = mapOf("ancestor" to TextArg.Name("Bram"), "town" to TextArg.Name("Hale"), "near" to TextArg.Name("Hale"))
  val remains = WorldTarget.remains(site, order)

  return QuestPlan(
    seed = QuestSeed(
      QuestSeed.Kind.HEIRLOOM, Actor(ActorType.SETTLEMENT, town), others = listOf(Actor(ActorType.SITE, site)),
      uniqueness = QuestSeed.Uniqueness.PERSONAL, fallen = QuestSeed.Fallen(site, order),
    ),
    motif = "heirloom",
    title = TextRef("QUESTGEN_HEIRLOOM_TITLE", args),
    startsAt = head,
    suggestedLevel = 1,
    steps = listOf(
      QuestPlan.Step(
        "hear_family",
        QuestObjective(ObjectiveKind.TALK, ObjectiveScope.PERSONAL, 1, target = head, text = TextRef("QUESTGEN_STEP_HEAR_FAMILY", args)),
      ),
      QuestPlan.Step(
        "find_heirloom",
        QuestObjective(ObjectiveKind.EXAMINE, ObjectiveScope.PERSONAL, 1, stage = 1, target = remains, text = TextRef("QUESTGEN_STEP_FIND_HEIRLOOM", args)),
      ),
      QuestPlan.Step(
        "return_heirloom",
        QuestObjective(
          ObjectiveKind.BRING, ObjectiveScope.PERSONAL, 1, stage = 2, itemId = HEIRLOOM_LOCKET, target = head,
          text = TextRef("QUESTGEN_STEP_RETURN_HEIRLOOM", args),
        ),
      ),
    ),
    score = 1.0,
  )
}

const val HEIRLOOM_LOCKET = 823L

/** A race to bring down the world boss [monster] of [species]: hear of it from [giver], then kill it. */
fun slayBossPlan(monster: Int, species: Long, giver: WorldTarget): QuestPlan {
  val args = mapOf("monster" to TextArg.Name("Gloomfang"), "town" to TextArg.Name("Hale"), "near" to TextArg.Name("Hale"))

  return QuestPlan(
    seed = QuestSeed(QuestSeed.Kind.SLAY_BOSS, Actor(ActorType.MONSTER, monster), uniqueness = QuestSeed.Uniqueness.UNIQUE),
    motif = "slay_boss",
    title = TextRef("QUESTGEN_SLAY_BOSS_TITLE", args),
    startsAt = giver,
    suggestedLevel = 60,
    steps = listOf(
      QuestPlan.Step(
        "hear_boss",
        QuestObjective(ObjectiveKind.TALK, ObjectiveScope.PERSONAL, 1, target = giver, text = TextRef("QUESTGEN_STEP_HEAR_BOSS", args)),
      ),
      QuestPlan.Step(
        "slay_boss",
        QuestObjective(
          ObjectiveKind.KILL, ObjectiveScope.PERSONAL, 1, stage = 1, speciesId = species, target = WorldTarget.lair(77),
          text = TextRef("QUESTGEN_STEP_SLAY_BOSS", args),
        ),
      ),
    ),
    score = 1.0,
  )
}

/** The temple of [town] asks for [amount] of [good] on the boards. */
fun templeNeedPlan(town: Int, good: Long, amount: Int, level: Int = 1): QuestPlan {
  val args = mapOf("town" to TextArg.Name("Hale"))

  return QuestPlan(
    seed = QuestSeed(
      QuestSeed.Kind.TEMPLE_NEED, Actor(ActorType.SETTLEMENT, town), uniqueness = QuestSeed.Uniqueness.SHARED,
      need = QuestSeed.Need(good, amount),
    ),
    motif = "temple_need",
    title = TextRef("QUESTGEN_TEMPLE_NEED_TITLE", args),
    startsAt = WorldTarget.settlement(town),
    suggestedLevel = level,
    steps = listOf(
      QuestPlan.Step(
        "deliver_goods",
        QuestObjective(ObjectiveKind.DELIVER_ITEM, ObjectiveScope.SHARED, amount, itemId = good, target = WorldTarget.settlement(town)),
      ),
    ),
    score = 1.0,
  )
}

/** An oath [avenger] swore for [slain], whom Varn slew: hear of it, then avenge on the shade or offer at both graves. */
fun vengeancePlan(avenger: Int, slain: Int, slayer: Int, level: Int = 30): QuestPlan {
  val args = mapOf("avenger" to TextArg.Name("Ilse"), "slain" to TextArg.Name("Bram"), "slayer" to TextArg.Name("Varn"))
  val teller = WorldTarget.townsfolk(42)
  val choices = listOf(
    QuestObjective.Choice("avenge", TextRef("QUESTGEN_CHOICE_AVENGE", args)),
    QuestObjective.Choice("forgive", TextRef("QUESTGEN_CHOICE_FORGIVE", args)),
  )

  return QuestPlan(
    seed = QuestSeed(
      QuestSeed.Kind.VENGEANCE, Actor(ActorType.FIGURE, avenger), listOf(Actor(ActorType.FIGURE, slain)), QuestSeed.Uniqueness.UNIQUE,
    ),
    motif = "vengeance",
    title = TextRef("QUESTGEN_VENGEANCE_TITLE", args),
    startsAt = teller,
    suggestedLevel = level,
    steps = listOf(
      QuestPlan.Step("hear_oath", QuestObjective(ObjectiveKind.TALK, ObjectiveScope.PERSONAL, 1, target = teller)),
      QuestPlan.Step("decide", QuestObjective(ObjectiveKind.DECIDE, ObjectiveScope.PERSONAL, 1, stage = 1, choices = choices)),
      QuestPlan.Step(
        "slay_shade",
        QuestObjective(
          ObjectiveKind.KILL, ObjectiveScope.PERSONAL, 1, speciesId = SHADE_SPECIES, stage = 2, target = WorldTarget.shade(slain),
          area = QuestArea.Around(100, 200, 80),
          afterChoice = "avenge",
        ),
      ),
      QuestPlan.Step(
        "offer_slain_grave",
        QuestObjective(
          ObjectiveKind.BRING, ObjectiveScope.PERSONAL, 1, itemId = BREAD_ID, stage = 2, target = WorldTarget.grave(slain),
          afterChoice = "forgive",
        ),
      ),
      QuestPlan.Step(
        "offer_slayer_grave",
        QuestObjective(
          ObjectiveKind.BRING, ObjectiveScope.PERSONAL, 1, itemId = BREAD_ID, stage = 2, target = WorldTarget.grave(slayer),
          afterChoice = "forgive",
        ),
      ),
    ),
    score = 1.0,
  )
}

const val SHADE_SPECIES = 129L
const val BREAD_ID = 46L
const val RUBBING_ID = 839L

/** House Varn, which ended with figure 6 and was founded by figure 9: hear of it, rub, bless and lay the rubbing back. */
fun houseClaimPlan(): QuestPlan {
  val args = mapOf("house" to TextArg.Name("Varn"))
  val teller = WorldTarget.townsfolk(42)
  val tomb = WorldTarget.grave(9)
  fun step(pattern: String, kind: ObjectiveKind, stage: Int, target: WorldTarget, itemId: Long? = null): QuestPlan.Step {
    return QuestPlan.Step(
      pattern,
      QuestObjective(kind, ObjectiveScope.GUILD, 1, itemId = itemId, stage = stage, target = target, text = TextRef("QUESTGEN_STEP", args)),
    )
  }

  return QuestPlan(
    seed = QuestSeed(QuestSeed.Kind.HOUSE_CLAIM, Actor(ActorType.FIGURE, 6), listOf(Actor(ActorType.CIV, 1)), QuestSeed.Uniqueness.UNIQUE),
    motif = "house_claim",
    title = TextRef("QUESTGEN_HOUSE_CLAIM_TITLE", args),
    startsAt = teller,
    suggestedLevel = 20,
    steps = listOf(
      step("hear_house", ObjectiveKind.TALK, 0, teller),
      step("rub_founder_tomb", ObjectiveKind.EXAMINE, 1, tomb),
      step("bless_rubbing", ObjectiveKind.EXAMINE, 2, WorldTarget.idol(2)),
      step("claim_house", ObjectiveKind.BRING, 3, tomb, itemId = RUBBING_ID),
    ),
    score = 1.0,
  )
}

val CULT = Actor(ActorType.CULT, 2)
val HUNTERS = Actor(ActorType.CIV, 1)
const val FAITHFUL_TOWN = 7
const val ACCUSER_TOWN = 9

/** The faithful of cult 2, hunted by people 1, hide in town 7: hear of them, find the sign, meet them, decide. */
fun cultPlan(): QuestPlan {
  val args = mapOf("cult" to TextArg.Name("the Ashen Choir"))
  val faithful = WorldTarget.townsfolk(TownsfolkIdentity.of(FAITHFUL_TOWN, 12, 0))
  fun step(pattern: String, kind: ObjectiveKind, stage: Int, target: WorldTarget, afterChoice: String? = null): QuestPlan.Step {
    return QuestPlan.Step(
      pattern,
      QuestObjective(kind, ObjectiveScope.PERSONAL, 1, stage = stage, target = target, text = TextRef("QUESTGEN_STEP", args), afterChoice = afterChoice),
    )
  }

  return QuestPlan(
    seed = QuestSeed(QuestSeed.Kind.CULT, CULT, listOf(HUNTERS), QuestSeed.Uniqueness.UNIQUE),
    motif = "cult",
    title = TextRef("QUESTGEN_CULT_TITLE", args),
    startsAt = WorldTarget.townsfolk(42),
    suggestedLevel = 25,
    steps = listOf(
      step("hear_cult", ObjectiveKind.TALK, 0, WorldTarget.townsfolk(42)),
      step("find_cult_sign", ObjectiveKind.EXAMINE, 1, WorldTarget.sanctuary(2)),
      step("meet_faithful", ObjectiveKind.TALK, 2, faithful),
      step("shelter_faithful", ObjectiveKind.TALK, 4, faithful, afterChoice = "shelter"),
      step("expose_cult", ObjectiveKind.TALK, 4, WorldTarget.townsfolk(TownsfolkIdentity.of(ACCUSER_TOWN, 2, 0)), afterChoice = "expose"),
    ),
    score = 1.0,
  )
}
