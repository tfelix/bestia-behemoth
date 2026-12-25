package net.bestia.zone.fixtures

import org.junit.jupiter.api.ClassDescriptor
import org.junit.jupiter.api.ClassOrderer
import org.junit.jupiter.api.ClassOrdererContext
import org.junit.jupiter.api.Order

/**
 * Runs the classes of each [HeavyFixture] back to back, in the enum's order, before all others. Others keep their order.
 *
 * Within a group JUnit's [Order] counts. A class that leaves its fixture in ruins is marked [LAST_OF_ITS_GROUP], so
 * nobody has to build the fixture again.
 */
class HeavyFixturesFirst : ClassOrderer {

  override fun orderClasses(context: ClassOrdererContext) {
    context.classDescriptors.sortWith(compareBy({ groupOf(it) }, { placeInGroup(it) }))
  }

  private fun groupOf(descriptor: ClassDescriptor): Int {
    return HeavyFixture.readBy(descriptor.testClass)?.ordinal ?: HeavyFixture.entries.size
  }

  private fun placeInGroup(descriptor: ClassDescriptor): Int {
    return descriptor.findAnnotation(Order::class.java).map { it.value }.orElse(Order.DEFAULT)
  }

  companion object {
    const val LAST_OF_ITS_GROUP = Int.MAX_VALUE
  }
}
