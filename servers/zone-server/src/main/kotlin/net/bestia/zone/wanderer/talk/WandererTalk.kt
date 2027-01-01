package net.bestia.zone.wanderer.talk

import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.conversation.ConversationKeys
import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.townsfolk.conversation.ConversationOption
import net.bestia.zone.townsfolk.conversation.OptionKind
import net.bestia.zone.wanderer.Activity
import net.bestia.zone.wanderer.CharacterLine
import net.bestia.zone.wanderer.CompanyState
import net.bestia.zone.wanderer.WandererCharacter
import net.bestia.zone.wanderer.WandererCharacter.Riddle
import net.bestia.zone.wanderer.WandererKeys
import net.bestia.zone.wanderer.persistence.Acquaintance
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase

/**
 * What one character says to one master today. Writes what it learns, such as a solved riddle, to [acquaintance],
 * which the caller stores.
 *
 * @property headingTo the name of the town the company is on its way to, if any
 */
class WandererTalk(
  private val character: WandererCharacter,
  private val company: CompanyState,
  private val acquaintance: Acquaintance,
  private val today: Long,
  private val isFirstMeeting: Boolean,
  private val headingTo: String?,
) {

  private val activities: Set<Activity>
    get() {
      return if (company.phase == Phase.STAYING) company.stop.activities else emptySet()
    }

  /** @return null for a topic this character has not offered */
  fun answer(topicId: Int): ConversationNode? {
    val story = WandererTopics.storyIndexOf(topicId)
    val answered = WandererTopics.answerOf(topicId)

    return when {
      topicId == WandererTopics.ROOT -> ConversationNode(line(opening()), rootOptions())
      topicId == WandererTopics.FAREWELL -> ConversationNode(line(CharacterLine.GOODBYE), emptyList(), isFarewell = true)
      topicId == WandererTopics.HEADING -> heading()
      topicId == WandererTopics.RIDDLE -> riddle()
      story != null -> story(story)
      answered != null -> judge(answered.first, answered.second)
      else -> null
    }
  }

  private fun opening(): CharacterLine {
    return when {
      company.phase == Phase.BROKEN_UP -> CharacterLine.MOURNING
      company.phase == Phase.TRAVELLING -> CharacterLine.ON_ROAD
      Activity.REST in activities -> CharacterLine.RESTING
      isFirstMeeting -> CharacterLine.GREETING
      else -> CharacterLine.WELCOME_BACK
    }
  }

  private fun rootOptions(): List<ConversationOption> {
    val options = ArrayList<ConversationOption>()
    if (Activity.TELL_STORIES in activities) {
      character.stories.mapIndexedTo(options) { index, story ->
        ConversationOption(WandererTopics.story(index), TextRef(WandererKeys.storyAsk(character.id, story)))
      }
    }
    if (offersRiddle()) options += ConversationOption(WandererTopics.RIDDLE, TextRef(WandererKeys.ASK_RIDDLE))
    if (headingTo != null) options += ConversationOption(WandererTopics.HEADING, TextRef(WandererKeys.ASK_HEADING))
    options += ConversationOption(WandererTopics.FAREWELL, TextRef(ConversationKeys.FAREWELL), OptionKind.END)

    return options
  }

  private fun story(index: Int): ConversationNode? {
    val story = character.stories.getOrNull(index)?.takeIf { Activity.TELL_STORIES in activities } ?: return null
    return leaf(TextRef(WandererKeys.story(character.id, story)))
  }

  private fun heading(): ConversationNode? {
    val town = headingTo ?: return null
    return leaf(line(CharacterLine.HEADING, mapOf(WandererKeys.SLOT_TOWN to TextArg.Name(town))))
  }

  private fun riddle(): ConversationNode? {
    if (!offersRiddle()) return null
    if (hasTriedToday()) return leaf(line(CharacterLine.RIDDLE_ENOUGH))

    // Another one each day, so a hard one does not stand in the way of the rest.
    val open = unsolved()
    val riddle = open[(today % open.size).toInt()]
    val index = character.riddles.indexOf(riddle)
    val answers = (1..riddle.answers).map {
      ConversationOption(WandererTopics.answer(index, it), TextRef(WandererKeys.riddleAnswer(character.id, riddle.id, it)))
    }

    return ConversationNode(TextRef(WandererKeys.riddle(character.id, riddle.id)), answers + back())
  }

  /** One try per Bestia day, checked here because a client can send any answer without being asked. */
  private fun judge(riddleIndex: Int, answer: Int): ConversationNode? {
    val riddle = character.riddles.getOrNull(riddleIndex) ?: return null
    if (!offersRiddle() || riddle !in unsolved() || answer !in 1..riddle.answers) return null
    if (hasTriedToday()) return leaf(line(CharacterLine.RIDDLE_ENOUGH))

    acquaintance.triedOnDay = today
    if (answer != riddle.right) return leaf(TextRef(WandererKeys.riddleWrong(character.id, riddle.id, answer)))
    acquaintance.solve(riddle.id)

    return leaf(line(CharacterLine.RIDDLE_RIGHT))
  }

  private fun offersRiddle(): Boolean {
    return Activity.POSE_RIDDLES in activities && unsolved().isNotEmpty()
  }

  private fun unsolved(): List<Riddle> {
    val solved = acquaintance.solvedRiddles()
    return character.riddles.filter { it.id !in solved }
  }

  private fun hasTriedToday(): Boolean {
    return acquaintance.triedOnDay == today
  }

  private fun leaf(speech: TextRef): ConversationNode {
    return ConversationNode(speech, listOf(back()))
  }

  private fun back(): ConversationOption {
    return ConversationOption(WandererTopics.ROOT, TextRef(ConversationKeys.BACK), OptionKind.BACK)
  }

  /** The same phrasing all day for one master, another the next day. */
  private fun line(line: CharacterLine, args: Map<String, TextArg> = emptyMap()): TextRef {
    val variants = character.lines[line] ?: 1
    val variant = Math.floorMod(today + acquaintance.masterId, variants.toLong()).toInt() + 1

    return TextRef(WandererKeys.line(character.id, line, variant), args)
  }
}
