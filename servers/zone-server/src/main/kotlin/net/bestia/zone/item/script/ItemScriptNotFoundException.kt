package net.bestia.zone.item.script

import net.bestia.zone.BestiaException

class ItemScriptNotFoundException(itemIdentifier: String) : BestiaException(
  "ITEM_SCRIPT_NOT_FOUND",
  "Script for item $itemIdentifier does not exist"
)
