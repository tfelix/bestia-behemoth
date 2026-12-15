package net.bestia.zone.ecs.codec

import net.bestia.zone.ecs.core.DirtyFlag
import java.awt.Color
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.time.Duration
import java.time.Instant
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** Which classes are carried to another node, and how [HandoverCheck] takes a class apart. */
internal object CodecTypes {

  /**
   * Whether [ValueCodec] may write or build an instance of the class named [className]: a scalar, an array of
   * accepted values, a plain collection or one of [isStruct]. Asked by name, before the class is used, on both
   * nodes, so bytes from another node never make this one load a class it would refuse.
   */
  fun isAccepted(className: String): Boolean {
    return accepted.computeIfAbsent(className) { name ->
      val type = runCatching { Class.forName(name, false, CodecTypes::class.java.classLoader) }.getOrNull()
      type != null && isAccepted(type)
    }
  }

  private fun isAccepted(type: Class<*>): Boolean {
    return when {
      type.isPrimitive || type.isEnum || type in scalars -> true
      type.isArray -> isAccepted(type.componentType)
      isCollection(type) -> COLLECTION_PACKAGES.any { type.name.startsWith(it) }
      else -> isStruct(type)
    }
  }

  fun isCollection(type: Class<*>): Boolean {
    return Collection::class.java.isAssignableFrom(type) || Map::class.java.isAssignableFrom(type)
  }

  /** Carried as one value, with no fields of their own to look at. */
  val scalars: Set<Class<*>> = setOf(
    java.lang.Boolean::class.java, java.lang.Byte::class.java, java.lang.Short::class.java,
    java.lang.Integer::class.java, java.lang.Long::class.java, java.lang.Float::class.java,
    java.lang.Double::class.java, java.lang.Character::class.java, String::class.java,
    Instant::class.java, Duration::class.java, Color::class.java,
    BooleanArray::class.java, ByteArray::class.java, IntArray::class.java, LongArray::class.java,
    FloatArray::class.java, DoubleArray::class.java,
  )

  /**
   * Whether a class is taken apart field by field. Only the game's own classes and a few plain Kotlin holders:
   * anything else may hold a thread, a connection or a service, which mean nothing on another node. A lambda
   * or an anonymous object is behaviour, and the other node could not even find its class.
   */
  fun isStruct(type: Class<*>): Boolean {
    if (type.isSynthetic || type.isHidden || type.isAnonymousClass) return false

    return type.name.startsWith(OWN_PACKAGE) || type.name in PLAIN_HOLDERS
  }

  /** The state of an instance. A [DirtyFlag] is none: it belongs to the store the component sits in. */
  fun fieldsOf(type: Class<*>): List<Field> {
    return fields.computeIfAbsent(type) { instanceFieldsOf(it).filter { field -> field.type != DirtyFlag::class.java } }
  }

  /** A Kotlin `object`: there is one of it, so it is named and never copied. */
  fun singletonOf(type: Class<*>): Any? {
    return singletons.computeIfAbsent(type) {
      val instance = it.declaredFields.firstOrNull { field -> field.name == "INSTANCE" && Modifier.isStatic(field.modifiers) }

      Optional.ofNullable(instance?.also { field -> field.isAccessible = true }?.get(null))
    }.orElse(null)
  }

  /** The [NotHandedOver] mark of a class, if it has one. */
  fun markToStayOf(type: Class<*>): NotHandedOver? {
    return marksToStay.computeIfAbsent(type) { Optional.ofNullable(it.getAnnotation(NotHandedOver::class.java)) }.orElse(null)
  }

  private fun instanceFieldsOf(type: Class<*>): List<Field> {
    return generateSequence(type) { it.superclass }
      .flatMap { it.declaredFields.asSequence() }
      .filter { !Modifier.isStatic(it.modifiers) }
      .onEach { it.isAccessible = true }
      .toList()
  }

  // Reflection per written value would cost more than the writing.
  private val fields = ConcurrentHashMap<Class<*>, List<Field>>()
  private val singletons = ConcurrentHashMap<Class<*>, Optional<Any>>()
  private val marksToStay = ConcurrentHashMap<Class<*>, Optional<NotHandedOver>>()
  private val accepted = ConcurrentHashMap<String, Boolean>()

  private val COLLECTION_PACKAGES = listOf("java.util.", "kotlin.collections.")

  private const val OWN_PACKAGE = "net.bestia."

  private val PLAIN_HOLDERS = setOf(
    "kotlin.Pair", "kotlin.Triple",
    "kotlin.ranges.ClosedFloatRange", "kotlin.ranges.ClosedDoubleRange", "kotlin.ranges.IntRange", "kotlin.ranges.LongRange",
  )
}
