package net.bestia.zone.cards.dealer

import net.bestia.zone.ecs.core.Component

/** Marks the card dealer of the settlement [settlementIndex]. */
data class CardDealer(val settlementIndex: Int) : Component
