package net.bestia.zone.util

import net.bestia.text.WordFilter
import java.text.Normalizer

/**
 * The rule for a name other players read, such as a master's or a party's. Printable ASCII with single spaces: a
 * name must not hide control or direction characters, pass for another with a look-alike letter, or differ from
 * another only in its spacing, and must not use a word of [WordFilter]. The characters of markup are left out too,
 * so a name reads the same wherever it is shown.
 */
object DisplayName {

  private val SPACES = Regex(" +")

  /** The name as it is stored, or null when it is blank, longer than [maxLength] or has a character not allowed. */
  fun normalizeOrNull(raw: String, maxLength: Int): String? {
    return normalize(raw, maxLength) { it.code in PRINTABLE_ASCII && it !in MARKUP }
  }

  /**
   * The name as it is stored, or null when it is blank, longer than [maxLength] or more than one or two words:
   * only letters and digits, with at most one space between two words, and no punctuation or symbols. A letter may
   * carry a Latin accent, so "René" and "Åsa Lind" pass while "Вob" with a Cyrillic "В" and "Big Bob 2" do not.
   */
  fun normalizeWordsOrNull(raw: String, maxLength: Int): String? {
    // Composed first, so an "e" followed by a combining grave is the one letter "è" and not a refused mark.
    val name = normalize(Normalizer.normalize(raw, Normalizer.Form.NFC), maxLength, ::isWordChar)

    // Trimmed and collapsed by now, so a space left over can only be between two words.
    return name?.takeIf { it.count { c -> c == ' ' } <= 1 }
  }

  private fun normalize(raw: String, maxLength: Int, isAllowed: (Char) -> Boolean): String? {
    val name = raw.trim().replace(SPACES, " ")

    if (name.isEmpty() || name.length > maxLength || !name.all(isAllowed) || !WordFilter.standard.allowsName(name)) {
      return null
    }

    return name
  }

  private fun isWordChar(c: Char): Boolean {
    return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == ' ' || (c in ACCENTED_LATIN && c.isLetter())
  }

  private val PRINTABLE_ASCII = 32..126

  private const val MARKUP = "<>&\""

  /** Latin-1 Supplement and Latin Extended-A, where `isLetter` leaves out the signs × and ÷ sitting among the letters. */
  private val ACCENTED_LATIN = 'À'..'ž'
}
