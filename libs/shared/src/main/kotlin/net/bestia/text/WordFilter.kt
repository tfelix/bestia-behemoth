package net.bestia.text

import java.text.Normalizer

/**
 * Finds bad words in what players type, from the lists in `resources/wordfilter/`. A name with one is refused by the
 * server; chat is masked by each client on its own, so a player can turn that off. The Godot client (`WordFilter.cs`)
 * and the web client (`wordFilter.ts`) carry ports of this class, held to it by `wordfilter-vectors.json`.
 */
class WordFilter(contains: String, words: String, allow: String, reserved: String) {

  private val contains = entriesOf(contains)
  private val words = entriesOf(words)
  private val allow = entriesOf(allow)
  private val reserved = entriesOf(reserved)

  /** False when a word of [name], or all of it read without its spaces ("F u c k"), is bad or reserved. */
  fun allowsName(name: String): Boolean {
    val tokens = tokensOf(name)
    if (tokens.any { it.isWord && isBad(it.runs, forName = true) }) {
      return false
    }

    return !isBad(runsOf(tokens.flatMap { it.letters }), forName = true)
  }

  /** [text] with every bad word replaced by as many `*`, so the line keeps its length. */
  fun mask(text: String): String {
    val chars = text.toCharArray()
    for (token in tokensOf(text)) {
      if (token.isWord && isBad(token.runs, forName = false)) {
        chars.fill('*', token.letters.first().at, token.letters.last().at + 1)
      }
    }

    return String(chars)
  }

  private fun isBad(runs: List<Run>, forName: Boolean): Boolean {
    if (words.any { isWhole(runs, it) } || (forName && reserved.any { isWhole(runs, it) })) {
      return true
    }

    return contains.any { entry ->
      occurrencesOf(runs, entry).any { at -> !isAllowedAt(runs, at, entry.size) }
    }
  }

  private fun isAllowedAt(runs: List<Run>, at: Int, length: Int): Boolean {
    return allow.any { entry ->
      occurrencesOf(runs, entry).any { start -> start <= at && start + entry.size >= at + length }
    }
  }

  /** A letter of the folded text and the index of the char it came from; [real] is false for a leetspeak digit. */
  private class Letter(val char: Char, val at: Int, val real: Boolean)

  private class Token(val letters: List<Letter>) {
    val runs = runsOf(letters)

    /** "455" is a number, not a leetspeak "ass". */
    val isWord = letters.any { it.real }
  }

  /** A letter and how often it follows itself: in a text the count it has, in an entry the least it needs. */
  private data class Run(val char: Char, val count: Int)

  companion object {

    /** The lists as shipped. */
    val standard: WordFilter by lazy {
      WordFilter(resource("contains.txt"), resource("words.txt"), resource("allow.txt"), resource("reserved.txt"))
    }

    private val SPELLED_OUT = mapOf('ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'ß' to "ss")

    private val LEET = mapOf(
      '0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's',
    )

    private fun resource(name: String): String {
      val stream = WordFilter::class.java.getResourceAsStream("/wordfilter/$name")
        ?: error("wordfilter/$name is missing from the classpath")

      return stream.reader(Charsets.UTF_8).use { it.readText() }
    }

    private fun entriesOf(list: String): List<List<Run>> {
      return list.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { runsOf(tokensOf(it).flatMap { token -> token.letters }) }
        .filter { it.isNotEmpty() }
    }

    private fun tokensOf(text: String): List<Token> {
      val tokens = mutableListOf<Token>()
      var current = mutableListOf<Letter>()
      for ((at, char) in text.withIndex()) {
        val folded = fold(char, at)
        if (folded != null) {
          current += folded
        } else if (current.isNotEmpty()) {
          tokens += Token(current)
          current = mutableListOf()
        }
      }
      if (current.isNotEmpty()) {
        tokens += Token(current)
      }

      return tokens
    }

    /** The letters [char] reads as, none for a combining accent, or null when it separates two words. */
    private fun fold(char: Char, at: Int): List<Letter>? {
      // A lone half of an emoji cannot be normalized, and an emoji is no letter anyway.
      if (char.isSurrogate()) {
        return null
      }

      val lower = char.lowercaseChar()
      val spelled = SPELLED_OUT[lower]
        ?: Normalizer.normalize(lower.toString(), Normalizer.Form.NFD)
          .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

      return spelled.map { c ->
        val read = LEET[c] ?: c
        if (!read.isLetter()) {
          return null
        }
        Letter(read, at, real = c.isLetter())
      }
    }

    private fun runsOf(letters: List<Letter>): List<Run> {
      val runs = mutableListOf<Run>()
      for (letter in letters) {
        val last = runs.lastOrNull()
        if (last?.char == letter.char) {
          runs[runs.size - 1] = Run(letter.char, last.count + 1)
        } else {
          runs += Run(letter.char, 1)
        }
      }

      return runs
    }

    private fun isWhole(runs: List<Run>, entry: List<Run>): Boolean {
      return runs.size == entry.size && fitsAt(runs, 0, entry)
    }

    private fun occurrencesOf(runs: List<Run>, entry: List<Run>): List<Int> {
      return (0..runs.size - entry.size).filter { fitsAt(runs, it, entry) }
    }

    private fun fitsAt(runs: List<Run>, at: Int, entry: List<Run>): Boolean {
      return entry.indices.all { i -> runs[at + i].char == entry[i].char && runs[at + i].count >= entry[i].count }
    }
  }
}
