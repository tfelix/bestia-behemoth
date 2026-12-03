package net.bestia.zone.master.skill.respec

import net.bestia.zone.ecs.core.Component

/** How often this master had its skills forgotten. Never goes down, so every respec costs at least the last one. */
class SkillRespecs(var count: Int = 0) : Component
