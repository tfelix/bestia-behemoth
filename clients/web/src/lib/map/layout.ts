import type { Place, Region, Service } from '#lib/api/model.ts';
import { Taken } from './boxes';
import { nameSettlements, nameSites, SYMBOLS_FROM_LEVEL, type Measure, type PlaceName } from './placeNames';
import { nameRegions, REGIONS_FROM_LEVEL, type RegionName } from './regionNames';
import { placeServices, type ServiceGroup } from './serviceGroups';
import { byImportance, isHiddenSite, placeSites, type SiteSymbol } from './sites';

/** Sites are named this far out, as in the game; further out only settlements are. */
const SITE_NAMES_TO_LEVEL = 3;

export type Known = { places: Place[]; services: Service[]; regions: Region[] };

export type Layout = {
	/** The settlements whose symbol is in the tiles, named or not. */
	symbols: Place[];
	names: PlaceName[];
	sites: SiteSymbol[];
	services: ServiceGroup[];
	regions: RegionName[];
};

/** Tells the things on the map apart by all that is known of them: under one id a kind or a name may change. */
export function spotKey(what: string, shown: Place | Region | Service[]): string {
	return `${what} ${JSON.stringify(shown)}`;
}

/**
 * What of everything [known] is drawn at [zoom], and where, so that nothing covers anything else. What comes first
 * here takes its room first. [hidden] holds the kinds and groups the legend switched off.
 */
export function layOut(known: Known, zoom: number, hidden: readonly string[], measure: Measure): Layout {
	const taken = new Taken();
	const level = 0 - zoom;
	const settlements = known.places.filter((it) => it.tier != null);
	const shown = known.places.filter((it) => it.tier == null && !isHiddenSite(it.kind, hidden)).sort(byImportance);

	const names = nameSettlements(settlements, zoom, taken, measure);
	const sites = placeSites(shown, zoom, taken);
	const services = placeServices(known.services.filter((it) => !hidden.includes(it.kind)), zoom, taken);
	if (level <= SITE_NAMES_TO_LEVEL) names.push(...nameSites(sites.map((it) => it.place), zoom, taken, measure));
	const regions = level >= REGIONS_FROM_LEVEL ? nameRegions(known.regions, zoom, taken, measure) : [];

	return { symbols: level >= SYMBOLS_FROM_LEVEL ? settlements : [], names, sites, services, regions };
}
