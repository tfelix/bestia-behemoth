package net.bestia.zone.wanderer.talk

import net.bestia.zone.townsfolk.conversation.Topics

/** The topic ids of a written character. Counted by its place in `wanderers.yml`, so an id is good for one talk. */
object WandererTopics {
  const val ROOT = Topics.ROOT
  const val FAREWELL = 1
  const val HEADING = 2
  const val RIDDLE = 3

  private const val STORY = 1_000
  private const val ANSWER = 10_000
  private const val ANSWERS_PER_RIDDLE = 10

  fun story(index: Int): Int {
    return STORY + index
  }

  /** @return null when [topicId] is no story */
  fun storyIndexOf(topicId: Int): Int? {
    return (topicId - STORY).takeIf { topicId in STORY until ANSWER }
  }

  fun answer(riddleIndex: Int, answer: Int): Int {
    return ANSWER + riddleIndex * ANSWERS_PER_RIDDLE + answer
  }

  /** @return the riddle's index and the number of the answer from 1, or null when [topicId] is no answer */
  fun answerOf(topicId: Int): Pair<Int, Int>? {
    if (topicId < ANSWER) return null
    val local = topicId - ANSWER

    return local / ANSWERS_PER_RIDDLE to local % ANSWERS_PER_RIDDLE
  }
}
