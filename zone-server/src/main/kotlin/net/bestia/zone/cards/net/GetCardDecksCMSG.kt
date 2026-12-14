package net.bestia.zone.cards.net

import net.bestia.zone.message.CMSG

data class GetCardDecksCMSG(override val playerId: Long) : CMSG
