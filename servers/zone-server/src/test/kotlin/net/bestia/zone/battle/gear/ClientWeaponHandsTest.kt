package net.bestia.zone.battle.gear

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The client decides which hand to take off before an equip from its own copies of [WeaponType]'s hand rules in
 * `equipment_slot.gd`. Nothing else keeps the two in step.
 */
class ClientWeaponHandsTest {

  @Test
  fun `the client's two-handed weapons are the server's`() {
    assertEquals(
      WeaponType.entries.filter { it.twoHanded }.map { it.name }.toSet(),
      clientList("TWO_HANDED"),
      "Set TWO_HANDED in $EQUIPMENT_SLOT to match",
    )
  }

  @Test
  fun `the client's dual wieldable weapons are the server's`() {
    assertEquals(
      WeaponType.entries.filter { it.isDualWieldable }.map { it.name }.toSet(),
      clientList("DUAL_WIELDABLE"),
      "Set DUAL_WIELDABLE in $EQUIPMENT_SLOT to match",
    )
  }

  private fun clientList(name: String): Set<String> {
    val source = File(repoRoot(), EQUIPMENT_SLOT).readText()
    val list = Regex("""^const $name: Array\[String] = \[(.*)]""", RegexOption.MULTILINE).find(source)
      ?: error("No const $name in $EQUIPMENT_SLOT")

    return Regex(""""(\w+)"""").findAll(list.groupValues[1]).map { it.groupValues[1] }.toSet()
  }

  /** Walks up from the working directory, which Gradle sets to the module rather than to the checkout. */
  private fun repoRoot(): File {
    var dir: File? = File("").absoluteFile
    while (dir != null && !File(dir, "clients/godot").isDirectory) dir = dir.parentFile
    return dir ?: error("No checkout root above ${File("").absolutePath}")
  }

  private companion object {
    const val EQUIPMENT_SLOT = "clients/godot/src/Game/Item/equipment_slot.gd"
  }
}
