package net.bestia.zone.wanderer

/** The translation keys of written characters. `DialogDbSyncTask` checks the same shapes against `dialogs.csv`. */
object WandererKeys {

  const val ASK_HEADING = "WANDERER_ASK_HEADING"
  const val ASK_RIDDLE = "WANDERER_ASK_RIDDLE"
  const val SLOT_TOWN = "town"

  fun companyName(company: String): String {
    return "WANDERER_COMPANY_${company.uppercase()}"
  }

  fun line(character: String, line: CharacterLine, variant: Int): String {
    return "WANDERER_${character.uppercase()}_${line.name}_$variant"
  }

  fun storyAsk(character: String, story: String): String {
    return "${story(character, story)}_ASK"
  }

  fun story(character: String, story: String): String {
    return "WANDERER_${character.uppercase()}_STORY_$story"
  }

  fun riddle(character: String, riddle: String): String {
    return "WANDERER_${character.uppercase()}_RIDDLE_$riddle"
  }

  fun riddleAnswer(character: String, riddle: String, answer: Int): String {
    return "${riddle(character, riddle)}_ANSWER_$answer"
  }

  /** What the character makes of the wrong [answer]. */
  fun riddleWrong(character: String, riddle: String, answer: Int): String {
    return "${riddle(character, riddle)}_WRONG_$answer"
  }
}
