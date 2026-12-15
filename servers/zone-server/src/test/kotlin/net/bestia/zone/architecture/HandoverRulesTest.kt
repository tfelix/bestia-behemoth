package net.bestia.zone.architecture

import net.bestia.zone.ecs.codec.ComponentCodec
import net.bestia.zone.ecs.codec.HandoverCheck
import net.bestia.zone.ecs.codec.HandedOverAs
import net.bestia.zone.ecs.codec.NotHandedOver
import net.bestia.zone.ecs.codec.PackedForHandover
import net.bestia.zone.ecs.core.Component
import org.reflections.Reflections
import org.reflections.scanners.Scanners
import org.springframework.objenesis.ObjenesisStd
import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * An entity that changes nodes takes every component with it, or the component says why it stays behind.
 */
class HandoverRulesTest {

  @Test
  fun `a component is carried as it is, is packed by a porter, or says why it stays`() {
    val undecided = components()
      .filter { HandoverCheck.problemsOf(it).isNotEmpty() }
      .filterNot { it.isAnnotationPresent(NotHandedOver::class.java) || it.isAnnotationPresent(PackedForHandover::class.java) }
      .map { it.nameInZone() + ": " + HandoverCheck.problemsOf(it) }

    assertEquals(emptyList(), undecided)
  }

  @Test
  fun `what a porter packs can be carried`() {
    val problems = components()
      .mapNotNull { it.getAnnotation(PackedForHandover::class.java) }
      .flatMap { HandoverCheck.problemsOf(it.luggage.java) }

    assertEquals(emptyList(), problems)
  }

  @Test
  fun `an open interface names every implementation as travelling or staying`() {
    val scan = Reflections("net.bestia.zone", Scanners.TypesAnnotated, Scanners.SubTypes)
    val unnamed = scan.getTypesAnnotatedWith(HandedOverAs::class.java, true)
      .filter { it.isInterface }
      .flatMap { open ->
        val travelling = open.getAnnotation(HandedOverAs::class.java).implementations.map { it.java }
        scan.getSubTypesOf(open)
          .filter { it.isMainCode() && !it.isInterface && !it.isSynthetic && !it.isAnonymousClass }
          .filterNot { it in travelling || it.isAnnotationPresent(NotHandedOver::class.java) }
      }
      .map { it.name }

    assertEquals(emptyList(), unnamed)
  }

  /** With empty fields: this is about the mechanics of every class, such as a field that cannot be set. */
  @Test
  fun `every component that can be carried survives the trip`() {
    val objenesis = ObjenesisStd()
    val carried = components()
      .filter { HandoverCheck.problemsOf(it).isEmpty() && !it.isAnnotationPresent(NotHandedOver::class.java) }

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
