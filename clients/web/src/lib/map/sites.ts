import type { Place } from '#lib/api/model.ts';
import { boxAround, pixelOf, type Point, type Taken } from './boxes';

/**
 * The places that are no settlement, as the legend groups them. [key] stands for the whole group in the notebook's
 * list of hidden kinds, next to the service kinds; the game's legend uses the same keys.
 */
export const SITE_GROUPS = [
	{ key: 'SITES_BUILT', name: 'Buildings', kinds: ['FORT', 'MONASTERY', 'LIGHTHOUSE', 'ROADSIDE_INN', 'MINE', 'MONUMENT'] },
	{ key: 'SITES_SACRED', name: 'Shrines and curiosities', kinds: ['SANCTUARY', 'SHRINE', 'SEAL', 'POI'] },
	{ key: 'SITES_REMAINS', name: 'Ruins and graves', kinds: ['RUIN', 'ASH_RUIN', 'BATTLEFIELD', 'TOMB'] },
	{ key: 'SITES_NATURE', name: 'Natural dangers', kinds: ['WOUND', 'LAVA_POOL', 'VOLCANIC_VENT'] }
] as const;

/** Where two sites collide, the one further up the legend is drawn. */
const BY_IMPORTANCE: readonly string[] = SITE_GROUPS.flatMap((group) => group.kinds);

/** Edge of a drawn site icon in pixels. */
export const SITE_ICON = 20;

/** What the symbol fills of its icon, which has a wide margin. */
const SITE_INK = 14;

export type SiteSymbol = { place: Place; at: Point };

export function siteKindName(place: Pick<Place, 'kind' | 'poi'>): string {
	const kind = place.poi ?? (place.kind === 'POI' ? 'POINT_OF_INTEREST' : place.kind);
	return kind.charAt(0) + kind.slice(1).toLowerCase().replace(/_/g, ' ');
}

export function isHiddenSite(kind: string, hidden: readonly string[]): boolean {
	return SITE_GROUPS.some((group) => hidden.includes(group.key) && (group.kinds as readonly string[]).includes(kind));
}

/** The most important first, and always in the same order. */
export function byImportance(a: Place, b: Place): number {
	return rankOf(a) - rankOf(b) || (a.id < b.id ? -1 : 1);
}

function rankOf(place: Place): number {
	const rank = BY_IMPORTANCE.indexOf(place.kind);
	return rank < 0 ? BY_IMPORTANCE.length : rank;
}

/** The sites with room for their symbol. One that has none is left out, since a moved symbol would lie about where it is. */
export function placeSites(sites: Place[], zoom: number, taken: Taken): SiteSymbol[] {
	const symbols: SiteSymbol[] = [];
	for (const place of [...sites].sort(byImportance)) {
		const at = pixelOf(place, zoom);
		const box = boxAround(at, SITE_INK);
		if (!taken.isFree(box)) continue;
		taken.claim(box);
		symbols.push({ place, at });
	}
	return symbols;
}
