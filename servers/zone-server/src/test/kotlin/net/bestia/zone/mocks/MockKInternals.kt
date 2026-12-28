package net.bestia.zone.mocks

import java.lang.reflect.InvocationTargetException

/**
 * MockK state that has no public API. A MockK upgrade that moves a field fails every class that reads it, loudly,
 * rather than letting an extension go quiet.
 */
internal object MockKInternals {

  /** Null until the JVM's first mock: MockK sets its gateway up lazily. */
  fun gatewayOrNull(): Any? {
    val companion = Class.forName("io.mockk.MockKGateway").getDeclaredField("Companion").get(null)
    try {
      return (companion.javaClass.getMethod("getImplementation").invoke(companion) as () -> Any?)()
    } catch (e: InvocationTargetException) {
      if (e.cause is UninitializedPropertyAccessException) {
        return null
      }
      throw e
    }
  }

  /** Follows the field names of [path] from [owner]. */
  fun fieldOf(owner: Any, vararg path: String): Any {
    return path.fold(owner, ::readField)
  }

  private fun readField(owner: Any, name: String): Any {
    var type: Class<*>? = owner.javaClass
    while (type != null) {
      val field = type.declaredFields.firstOrNull { it.name == name }
      if (field != null) {
        field.isAccessible = true
        return field.get(owner)
      }
      type = type.superclass
    }
    throw IllegalStateException("MockK no longer has '$name' on ${owner.javaClass.name}; update its reader")
  }
}
