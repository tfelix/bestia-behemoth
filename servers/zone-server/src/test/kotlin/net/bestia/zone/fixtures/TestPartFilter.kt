package net.bestia.zone.fixtures

import org.junit.platform.engine.FilterResult
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.support.descriptor.ClassSource
import org.junit.platform.engine.support.descriptor.MethodSource
import org.junit.platform.launcher.PostDiscoveryFilter
import org.springframework.boot.test.context.SpringBootTest

/**
 * Keeps the tests of the part Gradle asked for (`testParts` in build.gradle). Without a part, every test runs.
 *
 * The first zone start costs a JVM half a minute or more, and every `@SpringBootTest` class after it reuses that zone.
 * So all of them run in one part, wherever they live, and the other parts never pay for it.
 */
class TestPartFilter : PostDiscoveryFilter {

  private val wanted = System.getProperty(PART_PROPERTY)?.let(TestPart::named)

  override fun apply(test: TestDescriptor): FilterResult {
    val testClass = classOf(test) ?: return FilterResult.included("not bound to a class")
    val part = TestPart.of(testClass)

    return FilterResult.includedIf(wanted == null || part == wanted, { "in part $part" }, { "belongs to part $part" })
  }

  private fun classOf(test: TestDescriptor): Class<*>? {
    return when (val source = test.source.orElse(null)) {
      is ClassSource -> source.getJavaClass()
      is MethodSource -> source.getJavaClass()
      else -> null
    }
  }

  private enum class TestPart {
    CLUSTER,
    SCENARIOS,
    REST;

    companion object {

      fun named(name: String): TestPart = valueOf(name.uppercase())

      fun of(testClass: Class<*>): TestPart {
        val outermost = generateSequence(testClass) { it.enclosingClass }.last()

        return when {
          outermost.isAnnotationPresent(SpringBootTest::class.java) -> SCENARIOS
          outermost.packageName.startsWith(CLUSTER_PACKAGE) -> CLUSTER
          else -> REST
        }
      }
    }
  }

  private companion object {
    const val PART_PROPERTY = "bestia.testPart"
    const val CLUSTER_PACKAGE = "net.bestia.zone.cluster"
  }
}
