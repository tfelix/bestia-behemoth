/**
 * Bestia orders as the Fine-tune form edits them, mirroring what the zone accepts: which jobs take a fallback, the
 * limits of each number, and which rule actions each condition allows. The zone checks all of it again.
 */
import type {
	Bestia,
	BestiaOrders,
	BestiaPlace,
	OrderCareItems,
	OrderGatherFilter,
	OrderNumbers,
	OrderPreset,
	OrderRoute,
	OrderRuleLine,
	OrderSheet
} from '#lib/api/model.ts';

/** The jobs that can run out of work, and so hand over to a fallback. */
export const TAKES_FALLBACK = ['GATHER', 'CRAFT', 'TEND', 'MINE', 'BUILD', 'TRANSPORT', 'COURIER', 'FOLLOW'];

/** Whether a species may take a job; a roster that names no jobs leaves the check to the zone. */
export function mayTake(allowedJobs: string[] | undefined, job: string): boolean {
	return !allowedJobs?.length || allowedJobs.includes(job);
}

/** What a job may fall back to: any other job but rest and follow, which needs you there. */
export function fallbacksFor(job: string): string[] {
	if (!TAKES_FALLBACK.includes(job)) return [];
	return ['GUARD', 'GATHER', 'CRAFT', 'TEND', 'MINE', 'BUILD', 'TRANSPORT', 'COURIER'].filter((other) => other !== job);
}

export type NumberKey = keyof OrderNumbers;

export const NUMBERS: { key: NumberKey; name: string; min: number; max: number; unit: string }[] = [
	{ key: 'retreatBelowHealthPct', name: 'Retreat below', min: 0, max: 90, unit: '% HP' },
	{ key: 'eatBelowStaminaPct', name: 'Eat below', min: 10, max: 90, unit: '% stamina' },
	{ key: 'healBelowHealthPct', name: 'Heal below', min: 10, max: 90, unit: '% HP' },
	{ key: 'haulAtLoadPct', name: 'Haul at', min: 30, max: 100, unit: '% load' },
	{ key: 'areaRadius', name: 'Area radius', min: 4, max: 64, unit: 'tiles' }
];

export const MAX_RULES = 8;

/** Items a bestia may use to look after itself, beyond common food and bandages, and those it must leave alone. */
export const CARE_LISTS: { key: keyof OrderCareItems; name: string }[] = [
	{ key: 'neverUse', name: 'Never use' },
	{ key: 'alsoUse', name: 'May also use' }
];

export const MAX_ITEMS = 8;

/** What a gatherer can be told to leave alone, in the zone's order. */
export const GATHER_CATEGORIES: { key: string; name: string; text: string }[] = [
	{ key: 'LOOSE', name: 'Loose things', text: 'Sticks, resin, loose stones, reeds' },
	{ key: 'PLANT', name: 'Plants', text: 'Herbs and shrubs' },
	{ key: 'TREE', name: 'Trees', text: 'Felled for logs and resin' },
	{ key: 'CRYSTAL', name: 'Mana crystals', text: 'Mana and aetherite crystals' }
];

/** The items gathering yields, as zone-server's prop-kinds.yml says: what is picked up, and a felled tree's loot. */
export const GATHERED_ITEMS = [6, 7, 30, 31, 32, 59, 108, 116, 118, 131, 142, 171, 172, 173, 174, 175, 230, 612];

/** When a carrier sets off from the start of its route. */
export const LEAVE_WHEN: { key: string; name: string }[] = [
	{ key: 'FULL_LOAD', name: 'A full load waits' },
	{ key: 'ANY', name: 'Anything waits' }
];

export const MAX_KEEP = 999;

/** The orders of a bestia that carries nothing. */
export function noRoute(): OrderRoute {
	return { toGuildStorage: false, carry: [], keepAmount: 0, leaveWhen: 'FULL_LOAD' };
}

/** The To picker's value: a chest place's id, or the guild storage. */
export const GUILD_STORAGE = 'guild';

export function routeEndOf(route: OrderRoute): string {
	return route.toGuildStorage ? GUILD_STORAGE : String(route.toPlaceId ?? '');
}

/** [route] ending where the To picker's [value] says. */
export function withRouteEnd(route: OrderRoute, value: string): OrderRoute {
	if (value === GUILD_STORAGE) return { ...route, toGuildStorage: true, toPlaceId: undefined };
	return { ...route, toGuildStorage: false, toPlaceId: value === '' ? undefined : Number(value) };
}

/** Whether the orders make it carry, as its job or while it has nothing else to do. */
export function carries(draft: OrderDraft): boolean {
	return draft.job === 'TRANSPORT' || (draft.fallbackJob === 'TRANSPORT' && fallbacksFor(draft.job).includes('TRANSPORT'));
}

/** A copy of [route] the zone takes: an amount to keep only with an item to keep. */
function routeOf(route: OrderRoute): OrderRoute {
	// Nothing comes back from the guild storage: a carrier only ever puts goods in.
	const keepItemId = route.toGuildStorage ? undefined : (route.keepItemId ?? undefined);
	return {
		fromPlaceId: route.fromPlaceId ?? undefined,
		toPlaceId: route.toGuildStorage ? undefined : (route.toPlaceId ?? undefined),
		toGuildStorage: route.toGuildStorage,
		carry: [...route.carry],
		keepItemId,
		keepAmount: keepItemId == null ? 0 : Math.min(Math.max(route.keepAmount || 1, 1), MAX_KEEP),
		leaveWhen: route.leaveWhen
	};
}

/** Whether the orders make it gather, as its job or while it has nothing else to do. */
export function gathers(draft: OrderDraft): boolean {
	return draft.job === 'GATHER' || (draft.fallbackJob === 'GATHER' && fallbacksFor(draft.job).includes('GATHER'));
}

/** [skip] with [category] skipped or not, in the zone's order so that an unchanged filter compares equal. */
export function withSkip(skip: string[], category: string, skipped: boolean): string[] {
	return GATHER_CATEGORIES.map((each) => each.key).filter((key) => (key === category ? skipped : skip.includes(key)));
}

/** [list] with [itemId] at its end, unless it holds it already or is full. */
export function withItem(list: number[], itemId: number): number[] {
	return list.includes(itemId) || list.length >= MAX_ITEMS ? list : [...list, itemId];
}

export const CONDITIONS: Record<string, { name: string; takesThreshold: boolean; actions: string[] }> = {
	STAMINA_BELOW: { name: 'Stamina below', takesThreshold: true, actions: ['EAT', 'REST_AT_HOME'] },
	HEALTH_BELOW: { name: 'HP below', takesThreshold: true, actions: ['HEAL', 'RETREAT'] },
	BAG_ABOVE: { name: 'Bag fuller than', takesThreshold: true, actions: ['HAUL_NOW'] },
	NIGHT: { name: 'It is night', takesThreshold: false, actions: ['REST_AT_HOME', 'KEEP_WORKING'] },
	DAY: { name: 'It is day', takesThreshold: false, actions: ['REST_AT_HOME', 'KEEP_WORKING'] },
	STRONGER_FOE_IN_SIGHT: { name: 'A stronger foe is in sight', takesThreshold: false, actions: ['RETREAT', 'HOLD_GROUND'] },
	STORM: { name: 'A storm is here', takesThreshold: false, actions: ['SHELTER', 'KEEP_WORKING'] }
};

export const ACTION_NAME: Record<string, string> = {
	EAT: 'eat',
	REST_AT_HOME: 'rest at home',
	HEAL: 'heal',
	RETREAT: 'retreat',
	HAUL_NOW: 'haul to the chest now',
	KEEP_WORKING: 'keep working',
	HOLD_GROUND: 'hold the ground',
	SHELTER: 'take shelter'
};

/** Everything the orders form edits. Numbers are a bestia's own while it follows a preset. */
export type OrderDraft = {
	job: string;
	courage: string;
	fallbackJob: string | null;
	numbers: OrderNumbers;
	rules: OrderRuleLine[];
	areaPlaceId: number | null;
	chestPlaceId: number | null;
	careItems: OrderCareItems;
	gatherFilter: OrderGatherFilter;
	/** The Bestia's own, kept while it follows a preset. */
	staysOutOfFights: boolean;
	route: OrderRoute;
	presetId: number | null;
};

export function draftOf(b: Bestia): OrderDraft {
	const following = b.presetId != null;
	return {
		job: b.job,
		courage: b.courage,
		fallbackJob: b.fallbackJob ?? null,
		numbers: { ...(following ? b.ownOverrides : b.overrides) },
		rules: (b.rules ?? []).map((rule) => ({ ...rule })),
		areaPlaceId: b.areaPlaceId ?? null,
		chestPlaceId: b.chestPlaceId ?? null,
		careItems: { neverUse: [...(b.careItems?.neverUse ?? [])], alsoUse: [...(b.careItems?.alsoUse ?? [])] },
		gatherFilter: { skip: [...(b.gatherFilter?.skip ?? [])], onlyItems: [...(b.gatherFilter?.onlyItems ?? [])] },
		staysOutOfFights: b.staysOutOfFights ?? false,
		route: b.route ? { ...b.route, carry: [...b.route.carry] } : noRoute(),
		presetId: b.presetId ?? null
	};
}

/** The request that gives [draft]. A bestia on a preset sends only its own numbers; the preset brings the rest. */
export function ordersOf(draft: OrderDraft): BestiaOrders {
	const numbers = withoutBlanks(draft.numbers);
	if (draft.presetId != null) {
		return {
			job: draft.job,
			courage: draft.courage,
			presetId: draft.presetId,
			overrides: numbers,
			rules: [],
			ownOverrides: {},
			careItems: { neverUse: [], alsoUse: [] },
			gatherFilter: { skip: [], onlyItems: [] },
			staysOutOfFights: draft.staysOutOfFights,
			route: noRoute()
		};
	}
	const fallbackJob = fallbacksFor(draft.job).includes(draft.fallbackJob ?? '') ? (draft.fallbackJob ?? undefined) : undefined;
	return {
		job: draft.job,
		courage: draft.courage,
		fallbackJob,
		overrides: numbers,
		rules: draft.rules.map(ruleOf),
		areaPlaceId: draft.areaPlaceId ?? undefined,
		chestPlaceId: draft.chestPlaceId ?? undefined,
		ownOverrides: {},
		careItems: { neverUse: [...draft.careItems.neverUse], alsoUse: [...draft.careItems.alsoUse] },
		gatherFilter: { skip: [...draft.gatherFilter.skip], onlyItems: [...draft.gatherFilter.onlyItems] },
		staysOutOfFights: draft.staysOutOfFights,
		route: carries(draft) ? routeOf(draft.route) : noRoute()
	};
}

export function sheetOf(draft: OrderDraft): OrderSheet {
	const { job, courage, fallbackJob, overrides, rules, areaPlaceId, chestPlaceId, careItems, gatherFilter, route } = ordersOf({ ...draft, presetId: null });
	return { job, courage, fallbackJob, overrides, rules, areaPlaceId, chestPlaceId, careItems, gatherFilter, route };
}

/** Whether [draft] differs from what [b] has now. */
export function changed(b: Bestia, draft: OrderDraft): boolean {
	return JSON.stringify(ordersOf(draft)) !== JSON.stringify(ordersOf(draftOf(b)));
}

/** Whether [draft], begun from [before], holds changes that can still be given: the preset and places it names exist. */
export function hasGivableChanges(before: Bestia, draft: OrderDraft, presets: OrderPreset[], places: BestiaPlace[]): boolean {
	const { presetId, areaPlaceId, chestPlaceId, route } = ordersOf(draft);
	const named = [areaPlaceId, chestPlaceId, route.fromPlaceId, route.toPlaceId].filter((id) => id != null);
	return (
		changed(before, draft) &&
		named.every((id) => places.some((place) => place.id === id)) &&
		(presetId == null || presets.some((preset) => preset.id === presetId))
	);
}

/** A new rule line, the first condition with its first action. */
export function newRule(): OrderRuleLine {
	return { condition: 'STAMINA_BELOW', threshold: 30, action: 'EAT' };
}

/** A line whose condition changed keeps a fitting action and a number only where one is taken. */
export function ruleOf(line: OrderRuleLine): OrderRuleLine {
	const condition = CONDITIONS[line.condition];
	const action = condition.actions.includes(line.action) ? line.action : condition.actions[0];
	const threshold = condition.takesThreshold ? (line.threshold ?? 30) : undefined;
	return { condition: line.condition, threshold, action };
}

/** An emptied field means "not overridden". */
function withoutBlanks(numbers: OrderNumbers): OrderNumbers {
	return Object.fromEntries(Object.entries(numbers).filter(([, value]) => typeof value === 'number' && !Number.isNaN(value))) as OrderNumbers;
}
