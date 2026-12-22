/** The game log as a GM searches it, and the words for what stands in it. */
import { getJson } from '#lib/api/client.ts';
import type { GameLogPage, GameLogRow, WorldRecords } from '#lib/api/model.ts';
import { itemName, speciesName } from '#lib/names.ts';

export type LogSearch = { master: string; item: string; instance: string; kind: string; from: string; to: string };

export const NO_SEARCH: LogSearch = { master: '', item: '', instance: '', kind: '', from: '', to: '' };

export const worldRecords = () => getJson<WorldRecords>('/v1/web-client/gm/world-records');

export function searchLog(search: LogSearch, before?: GameLogRow): Promise<GameLogPage> {
	return getJson<GameLogPage>(`/v1/web-client/gm/game-log?${logQuery(search, before)}`);
}

/** The query of a search; [before] is the last row of the page before. Empty fields are left out. */
export function logQuery(search: LogSearch, before?: Pick<GameLogRow, 'id' | 'epochMs'>): string {
	const query = new URLSearchParams();
	const set = (name: string, value: string | number | null) => value !== null && value !== '' && query.set(name, String(value));

	set('master', search.master.trim());
	set('item', search.item.trim());
	set('instance', search.instance.trim());
	set('kind', search.kind);
	set('fromEpochMs', epochOf(search.from));
	set('toEpochMs', epochOf(search.to));
	if (before) {
		set('beforeEpochMs', before.epochMs);
		set('beforeId', before.id);
	}
	return query.toString();
}

/** A `datetime-local` value, which is in the GM's own time zone. */
function epochOf(local: string): number | null {
	const at = local ? new Date(local).getTime() : NaN;
	return Number.isNaN(at) ? null : at;
}

/** What can be searched for. Kinds that are only counted never stand in the log. */
export const LOG_KINDS = [
	'ITEM', 'SESSION_START', 'SESSION_END', 'KILL', 'WORLD_BOSS_SLAIN', 'DEATH', 'PLAYER_KILL', 'OUTLAW_KILL', 'LEVEL_UP',
	'SKILL_LEARNED', 'CATCH', 'WORLD_BOSS_CAUGHT', 'BESTIA_HATCHED', 'PERFECT_BESTIA', 'BESTIA_LOST', 'CRAFT', 'RECIPE_DISCOVERED',
	'ITEM_UPGRADED', 'RARE_DROP', 'STRUCTURE_BUILT', 'STRUCTURE_LOST', 'TOWN_FOUNDED', 'TOWN_FELL', 'TOWN_DONATION', 'TOWN_GREW',
	'GUILD_FOUNDED', 'GUILD_LEVEL', 'STRONGHOLD_FOUNDED', 'STRONGHOLD_CAPTURED', 'STRONGHOLD_LOST', 'AREA_CHARTED',
	'PROVINCE_ENTERED', 'PROVINCE_CHARTED', 'PLACE_FOUND', 'CACHE_DUG', 'RELIC_FOUND', 'EMPYRITE_SEED_FOUND', 'STRONGBOX_FISHED',
	'PARCEL_DELIVERED', 'CARD_MATCH_WON', 'RIFT_SEALED', 'RIFT_KINDLED', 'TEMPLE_BUILT', 'CITADEL_BUILT', 'GOD_REMEMBERED',
	'HOUSE_CLAIMED', 'HONOR', 'THEFT', 'GM_COMMAND'
];

export function logKindLabel(kind: string): string {
	const words = kind.toLowerCase().replace(/_/g, ' ').replace(/^gm /, 'GM ');
	return words.charAt(0).toUpperCase() + words.slice(1);
}

const ABOUT_SPECIES = new Set(['KILL', 'WORLD_BOSS_SLAIN', 'DEATH', 'CATCH', 'WORLD_BOSS_CAUGHT', 'BESTIA_HATCHED', 'PERFECT_BESTIA', 'BESTIA_LOST']);
/** What `amount` says beyond "one". */
const LEVEL_IN_AMOUNT = new Set(['KILL', 'CATCH', 'BESTIA_LOST', 'LEVEL_UP', 'SKILL_LEARNED', 'GUILD_LEVEL']);

/** What a row is about, in one line. */
export function logText(row: GameLogRow): string {
	const parts: string[] = [];
	if (row.item) {
		const amount = row.kind === 'ITEM' ? `${row.amount > 0 ? '+' : '−'}${Math.abs(row.amount)} ` : row.amount !== 1 ? `${row.amount} ` : '';
		parts.push(`${amount}${itemName(row.item)}`);
	}
	if (row.subject) parts.push(ABOUT_SPECIES.has(row.kind) ? speciesName(row.subject) : row.subject);
	if (!row.item && LEVEL_IN_AMOUNT.has(row.kind)) parts.push(`level ${row.amount}`);
	else if (!row.item && row.amount !== 1) parts.push(String(row.amount));
	if (row.detail) parts.push(row.detail);
	return parts.join(' · ');
}
