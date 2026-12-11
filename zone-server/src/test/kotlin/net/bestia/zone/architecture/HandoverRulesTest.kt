package net.bestia.zone.architecture

import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.codec.HandoverCheck
import net.bestia.zone.ecs.codec.NotHandedOver
import net.bestia.zone.ecs.core.Component
import org.reflections.Reflections
import org.springframework.objenesis.ObjenesisStd
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * An entity that changes nodes takes every component with it, or the component says why it stays behind.
 */
class HandoverRulesTest {

  /**
   * Components the codec cannot carry yet and nobody has decided about. Each needs a field it can carry, or
   * [NotHandedOver] with a reason. May only shrink.
   */
  private val undecided = setOf(
    // Its plan, goals and behaviour tree hold functions. The memory is the part worth carrying, by key name.
    "ai.ecs.AiAgent",
    // Its footprint is an open interface with implementations in two slices.
    "battle.ecs.effects.AreaEffect",
  )

  @Test
  fun `a component can be carried to another node or says why not`() {
    val notCarried = components().filter { HandoverCheck.problemsOf(it).isNotEmpty() }
    val unexplained = notCarried.filterNot { it.isAnnotationPresent(NotHandedOver::class.java) }.map { it.nameInZone() }

    assertEquals(undecided.sorted(), unexplained.sorted())
  }

  @Test
  fun `a component that is said to stay behind really cannot be carried`() {
    val needless = components()
      .filter { it.isAnnotationPresent(NotHandedOver::class.java) && HandoverCheck.problemsOf(it).isEmpty() }
      .map { it.nameInZone() }

    // Not wrong by itself: a component may stay behind for another reason. Listed here so that it is a choice.
    assertEquals(emptyList(), needless)
  }

  /** With empty fields: this is about the mechanics of every class, such as a field that cannot be set. */
  @Test
  fun `every component that can be carried survives the trip`() {
    val objenesis = ObjenesisStd()
    val carried = components().filter { HandoverCheck.problemsOf(it).isEmpty() }

    for (type in carried) {
      val blank = type.kotlin.objectInstance ?: objenesis.newInstance(type)
      val sent = ComponentCodec.encode(blank)
      val copy = ComponentCodec.decode(sent)

      assertEquals(type, copy.javaClass)
      assertContentEquals(sent, ComponentCodec.encode(copy), "${type.name} changed on the way")
    }
  }

  private fun components(): List<Class<out Component>> {
    return Reflections("net.bestia.zone").getSubTypesOf(Component::class.java)
      .filter { !it.isInterface && !Modifier.isAbstract(it.modifiers) && it.isMainCode() }
      .sortedBy { it.name }
  }

  /** The test classes define components of their own. */
  private fun Class<*>.isMainCode(): Boolean {
    return "/main" in protectionDomain.codeSource.location.path
  }

  private fun Class<*>.nameInZone(): String {
    return name.removePrefix("net.bestia.zone.")
  }
}
