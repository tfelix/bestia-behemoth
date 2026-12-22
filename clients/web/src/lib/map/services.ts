import type { Position, Service } from '#lib/api/model.ts';
import { distance } from '#lib/travel.ts';
import { gameText } from '#lib/world.ts';

/** The kinds the game's legend lists, in its order. */
export const SERVICE_KINDS = ['MERCHANT', 'MARKET', 'INN', 'TEMPLE', 'GUARD', 'WARD_STONE', 'TOWN', 'POST_OFFICE', 'BESTIA_CENTER', 'EMPYRITE_SEED', 'STRONGHOLD', 'WORLD_EVENT', 'ATONEMENT_SHRINE'] as const;

export function serviceKindName(kind: string): string {
	return (SERVICE_KINDS as readonly string[]).includes(kind)
		? gameText(`SERVICE_${kind}`)
		: kind.charAt(0) + kind.slice(1).toLowerCase().replace(/_/g, ' ');
}

/** What it is: a trade such as "General store", or else its kind. */
export function tradeName(service: Service): string {
	return service.business
		? service.business.replace(/[_-]/g, ' ').replace(/^./, (c) => c.toUpperCase())
		: serviceKindName(service.kind);
}

/** Of every trade in [services] the shop nearest to [from], in the order of their names: a city has a dozen bakers. */
export function nearestOfEachTrade(services: Service[], from: Position): Service[] {
	const metres = (it: Service) => distance({ eastMetres: it.x, northMetres: it.y }, from);
	const nearest = new Map<string, Service>();
	for (const service of [...services].sort((a, b) => metres(a) - metres(b))) {
		if (!nearest.has(tradeName(service))) nearest.set(tradeName(service), service);
	}
	return [...nearest.values()].sort((a, b) => tradeName(a).localeCompare(tradeName(b)));
}

export function serviceName(service: Service): string {
	return service.settlement ? `${tradeName(service)} · ${service.settlement}` : tradeName(service);
}

export function serviceHours(service: Service): string {
	if (service.openFrom == null || service.openTo == null) return '';
	const hour = (h: number) => `${String(h).padStart(2, '0')}:00`;
	return `Open ${hour(service.openFrom)} - ${hour(service.openTo)}`;
}
