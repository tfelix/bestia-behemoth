package net.bestia.zone.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo
import com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import jakarta.persistence.Entity
import net.bestia.zone.BestiaException
import net.bestia.zone.architecture.ZoneClasses.ROOT
import net.bestia.zone.chat.ChatCommand
import net.bestia.zone.message.CMSG
import net.bestia.zone.message.IncomingMessageHandler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.repository.Repository

/** What each part of the zone may depend on. The packages at the bottom depend on nothing above them. */
@ReadsZoneClasses
class FeatureSliceRulesTest {

  @Test
  fun `util and geometry depend on nothing else in the zone`() {
    val leaves = arrayOf("$ROOT.util..", "$ROOT.geometry..")

    classes().that().resideInAnyPackage(*leaves)
      .should().onlyDependOnClassesThat(resideOutsideOfPackage("$ROOT..").or(resideInAnyPackage(*leaves)))
      .check(ZoneClasses.main)
  }

  /** The kernel the whole zone runs on: no Spring, no messages, no feature. */
  @Test
  fun `the ecs kernel depends only on itself, util and the JDK`() {
    classes().that().resideInAPackage("$ROOT.ecs.core..")
      .should().onlyDependOnClassesThat(
        resideInAnyPackage("$ROOT.ecs.core..", "$ROOT.util..", "java..", "kotlin..", "org.jetbrains.annotations..",
          "io.github.oshai.kotlinlogging..")
          .or(equivalentTo(BestiaException::class.java))
      )
      .check(ZoneClasses.main)
  }

  @Test
  fun `the configs depend only on the ecs kernel and Spring`() {
    classes().that().resideInAPackage("$ROOT.config..")
      .should().onlyDependOnClassesThat(
        resideInAnyPackage("$ROOT.config..", "$ROOT.ecs.core..", "java..", "kotlin..", "org.jetbrains.annotations..",
          "org.springframework..")
      )
      .check(ZoneClasses.main)
  }

  /** What a client can send a slice is one package to read: `<slice>.net`. */
  @Test
  fun `inbound messages, their handlers and chat commands live in a net package`() {
    val inbound = assignableTo(CMSG::class.java)
      .or(assignableTo(IncomingMessageHandler::class.java))
      .or(assignableTo(ChatCommand::class.java))

    classes().that(inbound).and().areNotInterfaces().and().resideOutsideOfPackage("$ROOT.message..")
      .and().doNotHaveFullyQualifiedName(ChatCommand::class.java.name)
      .should().resideInAPackage(NET)
      .check(ZoneClasses.main)
  }

  /** The inbound side calls services; nothing calls back into it. */
  @Test
  fun `nothing outside a net package depends on one`() {
    noClasses().that().resideOutsideOfPackage(NET)
      .should().dependOnClassesThat().resideInAPackage(NET)
      .check(ZoneClasses.main)
  }

  /** What a slice stores is one package to read: `<slice>.persistence`. */
  @Test
  fun `entities and repositories live in a persistence package`() {
    classes().that().areAnnotatedWith(Entity::class.java).or().areAssignableTo(Repository::class.java)
      .should().resideInAnyPackage("$ROOT.*.persistence..", "$ROOT.persistence..")
      .check(ZoneClasses.main)
  }

  @Test
  fun `every top-level package has a tier`() {
    val untiered = ZoneClasses.main.map { sliceOf(it) }.filter { it !in TIERS }.toSortedSet()

    assertEquals(sortedSetOf<String>(), untiered, "Add these packages to TIERS")
  }

  /**
   * A slice that needs something from a higher slice declares a port and lets the higher slice implement it.
   * A stack has no cycles, so this also keeps the slices free of them.
   */
  @Test
  fun `slices only depend on lower tiers`() {
    val found = backEdges()

    assertTrue(found.isEmpty()) {
      val listed = found.entries.joinToString("\n") { (edge, cause) -> "  $edge ($cause)" }
      "Dependencies that point up the stack:\n$listed"
    }
  }

  /** Each back edge with one dependency that causes it, so a failure says where to look. */
  private fun backEdges(): Map<String, String> {
    val found = sortedMapOf<String, String>()
    for (origin in ZoneClasses.main) {
      val from = sliceOf(origin)
      for (dependency in origin.directDependenciesFromSelf) {
        val target = dependency.targetClass
        if (!isZone(target)) {
          continue
        }
        val to = sliceOf(target)
        if (TIERS.indexOf(to) > TIERS.indexOf(from)) {
          found.putIfAbsent("$from -> $to", dependency.description)
        }
      }
    }
    return found
  }

  private fun isZone(javaClass: JavaClass): Boolean {
    return javaClass.packageName == ROOT || javaClass.packageName.startsWith("$ROOT.")
  }

  private fun sliceOf(zoneClass: JavaClass): String {
    return zoneClass.packageName.removePrefix(ROOT).removePrefix(".").substringBefore('.').ifEmpty { "root" }
  }

  private companion object {
    /** `..net..` would match every class, the root package is `net.bestia.zone`. */
    const val NET = "$ROOT.*.net.."

    /** The slices from the bottom up. `ecs` is the kernel `ecs.core`. */
    val TIERS = listOf(
      "root", "util", "geometry", "ecs", "config", "bus", "message", "session", "sync", "persistence", "notebook",
      "identity", "aoi", "entity", "logout", "navigation", "movement", "world", "cluster", "gamelog", "text", "chronicle", "structure", "water", "script", "place", "skill",
      "dialog", "battle", "workexp", "weather", "ground", "item", "fact", "quest", "bestia", "spoor", "prop", "settlement", "casting", "emote", "travel", "ai", "spawn", "worldboss",
      "account", "party", "guild", "compendium", "economy", "crafting", "cartography", "treasure", "townsfolk", "honor", "townworks", "postal", "keepsake", "master", "respawn", "inn", "trade", "auction", "blackboard", "reliquary", "heirloom", "cards", "questgen", "prose", "worldevent", "wanderer",
      "doomsday", "stronghold", "capture", "spellscroll", "teleport", "spellbinding", "scry", "breeding", "bestiastorage", "etching", "artificer", "fishing", "faction", "atonement", "chat", "poi", "control", "recap", "webclient", "socket", "metrics", "pantheon", "engine", "boot",
    )
  }
}
