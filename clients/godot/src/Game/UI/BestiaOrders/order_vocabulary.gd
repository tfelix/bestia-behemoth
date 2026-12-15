class_name OrderVocabulary

## What orders may say, as zone-server accepts them: the proto ordinals of SetBestiaAiConfigCMSG, which jobs take a
## fallback, the limits of each Fine-tune number and which actions each rule condition allows. The server checks
## all of it again; this only keeps the window from offering what it would refuse.

enum Job { UNSET, GUARD, REST, GATHER, CRAFT, MINE, BUILD, TRANSPORT, FOLLOW, TEND, COURIER }
enum Condition { UNSET, STAMINA_BELOW, HEALTH_BELOW, BAG_ABOVE, NIGHT, DAY, STRONGER_FOE_IN_SIGHT, STORM }
enum Action { UNSET, EAT, REST_AT_HOME, HEAL, RETREAT, HAUL_NOW, KEEP_WORKING, HOLD_GROUND, SHELTER }
enum GatherCategory { UNSET, LOOSE, PLANT, TREE, CRYSTAL }

## The PlaceKind ordinals of order_book_smsg.proto.
const PLACE_AREA := 1
const PLACE_CHEST := 2

const JOBS: Array[int] = [Job.GUARD, Job.GATHER, Job.CRAFT, Job.TEND, Job.MINE, Job.BUILD, Job.TRANSPORT, Job.COURIER, Job.FOLLOW, Job.REST]
## TIMID to BRAVE.
const COURAGE_STEPS: Array[int] = [1, 2, 3, 4, 5]

## The Route.LeaveWhen ordinals: a full load waits at the start, or anything.
const LEAVE_WHEN: Array[int] = [0, 1]
const MAX_KEEP := 999
## The route's To picker lists the guild storage beside the chest places, under an id no place has.
const GUILD_STORAGE_PICK := 2147483647

const MAX_RULES := 8
## In each list of items, such as the care items.
const MAX_ITEMS := 8

const GATHER_CATEGORIES: Array[int] = [
	GatherCategory.LOOSE, GatherCategory.PLANT, GatherCategory.TREE, GatherCategory.CRYSTAL,
]
## The items gathering yields, as zone-server's prop-kinds.yml says: what is picked up, and a felled tree's loot.
const GATHERED_ITEMS: Array[int] = [6, 7, 30, 31, 32, 59, 108, 116, 118, 131, 142, 171, 172, 173, 174, 175, 230, 612]

const THRESHOLD_MIN := 1
const THRESHOLD_MAX := 99
const NEW_RULE_THRESHOLD := 30

## Keyed like OrderSheet.Overrides, in the order Fine-tune lists them.
const NUMBERS := {
	"retreat_below_health_pct": Vector2i(0, 90),
	"eat_below_stamina_pct": Vector2i(10, 90),
	"heal_below_health_pct": Vector2i(10, 90),
	"haul_at_load_pct": Vector2i(30, 100),
	"area_radius": Vector2i(4, 64),
}

const _ACTIONS_OF := {
	Condition.STAMINA_BELOW: [Action.EAT, Action.REST_AT_HOME],
	Condition.HEALTH_BELOW: [Action.HEAL, Action.RETREAT],
	Condition.BAG_ABOVE: [Action.HAUL_NOW],
	Condition.NIGHT: [Action.REST_AT_HOME, Action.KEEP_WORKING],
	Condition.DAY: [Action.REST_AT_HOME, Action.KEEP_WORKING],
	Condition.STRONGER_FOE_IN_SIGHT: [Action.RETREAT, Action.HOLD_GROUND],
	Condition.STORM: [Action.SHELTER, Action.KEEP_WORKING],
}

const _TAKES_THRESHOLD: Array[int] = [Condition.STAMINA_BELOW, Condition.HEALTH_BELOW, Condition.BAG_ABOVE]
const _TAKES_FALLBACK: Array[int] = [Job.GATHER, Job.CRAFT, Job.TEND, Job.MINE, Job.BUILD, Job.TRANSPORT, Job.COURIER, Job.FOLLOW]


## What [param job] may fall back to while it has nothing to do: any other working job, never Follow, which needs
## you there. Empty when it takes none.
static func fallbacks_for(job: int) -> Array[int]:
	var fallbacks: Array[int] = []
	if job not in _TAKES_FALLBACK:
		return fallbacks
	for other in [Job.GUARD, Job.GATHER, Job.CRAFT, Job.TEND, Job.MINE, Job.BUILD, Job.TRANSPORT, Job.COURIER]:
		if other != job:
			fallbacks.append(other)
	return fallbacks


static func conditions() -> Array:
	return _ACTIONS_OF.keys()


static func actions_for(condition: int) -> Array:
	return _ACTIONS_OF.get(condition, [])


static func takes_threshold(condition: int) -> bool:
	return condition in _TAKES_THRESHOLD


## A rule line whose condition changed keeps a fitting action, and a number only where one is taken.
static func fitted(rule: Dictionary) -> Dictionary:
	var condition: int = rule["condition"]
	var actions := actions_for(condition)
	var action: int = rule["action"] if rule["action"] in actions else actions[0]
	var threshold := -1
	if takes_threshold(condition):
		threshold = rule["threshold"] if rule["threshold"] >= 0 else NEW_RULE_THRESHOLD
	return {"condition": condition, "action": action, "threshold": threshold}


## What a bestia could use on itself: the usable items, by name.
static func care_item_choices() -> Array[ItemResource]:
	return _items_by_name(func(item: ItemResource) -> bool: return item.type == ItemResource.ItemType.USABLE)


## Anything a carrier could be told to carry, by name.
static func all_item_choices() -> Array[ItemResource]:
	return _items_by_name(func(_item: ItemResource) -> bool: return true)


static func gathered_item_choices() -> Array[ItemResource]:
	return _items_by_name(func(item: ItemResource) -> bool: return item.item_id in GATHERED_ITEMS)


static func _items_by_name(wanted: Callable) -> Array[ItemResource]:
	var items: Array[ItemResource] = []
	for item in ItemDB.get_instance().all_items():
		if wanted.call(item):
			items.append(item)
	items.sort_custom(func(a: ItemResource, b: ItemResource) -> bool:
		return str(TranslationServer.translate(a.name_key)).naturalnocasecmp_to(str(TranslationServer.translate(b.name_key))) < 0)
	return items


static func new_rule() -> Dictionary:
	return {"condition": Condition.STAMINA_BELOW, "action": Action.EAT, "threshold": NEW_RULE_THRESHOLD}


static func job_name(job: int) -> String:
	return TranslationServer.translate("ORDERS_JOB_%d" % job)


static func courage_name(step: int) -> String:
	return TranslationServer.translate("ORDERS_COURAGE_%d" % step)
