package net.bestia.zone.crafting

import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.skill.SkillTargetType
import net.bestia.zone.skill.persistence.Skill

/** Rows that carry an id and an identifier, for importers that resolve one into the other. */
fun itemRows(idByIdentifier: Map<String, Long>): List<Item> {
  return idByIdentifier.map { (identifier, id) ->
    Item(id = id, identifier = identifier, weight = 1, type = Item.ItemType.ETC, material = ItemMaterial.entries.first())
  }
}

fun skillRows(idByIdentifier: Map<String, Long>): List<Skill> {
  return idByIdentifier.map { (identifier, id) ->
    Skill(
      id = id, identifier = identifier, strength = null, script = null, manaCost = 0, range = null,
      targetType = SkillTargetType.entries.first(), needsLineOfSight = false, requiredLevel = 0,
    )
  }
}
