package net.bestia.zone.item.container

/**
 * Who asked the inventory for a change, read off the call stack. Named here rather than passed in, so that no
 * caller can forget to say why an item moved.
 *
 * @param slice the package of the feature, such as `auction`
 */
data class Mover(val slice: String, val function: String) {

  companion object {
    private const val ZONE = "net.bestia.zone."
    private val HERE = Mover::class.java.packageName + "."
    private val UNKNOWN = Mover("unknown", "unknown")

    fun current(): Mover {
      return StackWalker.getInstance().walk { frames ->
        frames.filter { it.className.startsWith(ZONE) && !it.className.startsWith(HERE) }.findFirst().map(::of).orElse(UNKNOWN)
      }
    }

    private fun of(frame: StackWalker.StackFrame): Mover {
      val slice = frame.className.removePrefix(ZONE).substringBefore('.')
      val owner = frame.className.substringAfterLast('.')
      val type = owner.substringBefore('$')
      // A lambda is its own class or a synthetic method, both named `<function>$<something>`.
      val function = frame.methodName.takeUnless { it == "invoke" } ?: owner.substringAfter('$', "")
      return Mover(slice, "$type.${function.substringBefore('$')}")
    }
  }
}
