package net.bestia.text

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WordFilterTest {

  private val vectors: Vectors = jacksonObjectMapper().readValue(
    WordFilterTest::class.java.getResourceAsStream("/wordfilter-vectors.json")!!
  )

  @TestFactory
  fun namesAllowed(): List<DynamicTest> {
    return vectors.names.allowed.map { name ->
      DynamicTest.dynamicTest(name) { assertTrue(WordFilter.standard.allowsName(name), name) }
    }
  }

  @TestFactory
  fun namesRefused(): List<DynamicTest> {
    return vectors.names.refused.map { name ->
      DynamicTest.dynamicTest(name) { assertFalse(WordFilter.standard.allowsName(name), name) }
    }
  }

  @TestFactory
  fun chatMasked(): List<DynamicTest> {
    return vectors.chat.map { case ->
      DynamicTest.dynamicTest("\"${case.text}\"") { assertEquals(case.shown, WordFilter.standard.mask(case.text)) }
    }
  }

  private data class Vectors(val names: Names, val chat: List<ChatCase>)

  private data class Names(val allowed: List<String>, val refused: List<String>)

  private data class ChatCase(val text: String, val shown: String)
}
