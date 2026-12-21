import L from 'leaflet';
import { call } from '#lib/api/client.ts';
import type { MapMeta, Service } from '#lib/api/model.ts';
import { mapIcon } from '#lib/art.ts';
import { gameText } from '#lib/world.ts';
import { inWorld } from './tiles';

/** The finest-detail levels are the only ones the world lists every service at, as in the game. */
const SERVICES_MAX_LEVEL = 3;

/** The kinds the game's legend lists, in its order. */
export const SERVICE_KINDS = ['MERCHANT', 'MARKET', 'INN', 'TEMPLE', 'GUARD', 'WARD_STONE', 'TOWN', 'POST_OFFICE', 'BESTIA_CENTER', 'EMPYRITE_SEED', 'STRONGHOLD', 'WORLD_EVENT', 'ATONEMENT_SHRINE'] as const;

/** Listed at every zoom, as in the game: places players travel to from afar. */
const LANDMARK_KINDS: readonly string[] = ['EMPYRITE_SEED', 'STRONGHOLD', 'WORLD_EVENT', 'ATONEMENT_SHRINE'];

export function serviceKindName(kind: string): string {
	return (SERVICE_KINDS as readonly string[]).includes(kind)
		? gameText(`SERVICE_${kind}`)
		: kind.charAt(0) + kind.slice(1).toLowerCase().replace(/_/g, ' ');
}

/** The game's icon, or a plain coin for a kind the world has added since this build. */
function iconOf(kind: string): L.DivIcon {
	const url = mapIcon(`service_${kind.toLowerCase()}`);
	return L.divIcon({ className: 'service', html: url ? `<img src="${url}" alt="">` : '<span></span>', iconSize: [24, 24], iconAnchor: [12, 12] });
}

export function serviceName(service: Service): string {
	const what = service.business
		? service.business.replace(/[_-]/g, ' ').replace(/^./, (c) => c.toUpperCase())
		: serviceKindName(service.kind);
	return service.settlement ? `${what} · ${service.settlement}` : what;
}

export function serviceHours(service: Service): string {
	if (service.openFrom == null || service.openTo == null) return '';
	const hour = (h: number) => `${String(h).padStart(2, '0')}:00`;
	return `Open ${hour(service.openFrom)} - ${hour(service.openTo)}`;
}

/**
 * The shops, markets, inns, temples, guards and ward stones the master has charted, drawn at the zooms the game
 * draws them at. [hidden] says which kinds the master switched off - the same setting as the game's legend, from
 * the notebook. Call [restart] when it changes.
 */
export function servicesLayer(
	masterId: number,
	map: L.Map,
	meta: MapMeta,
	hidden: () => readonly string[],
	onService: (service: Service) => void
): { group: L.LayerGroup; restart: () => void } {
	const group = L.layerGroup();
	const loaded = new Set<string>();
	let generation = 0;

	const show = (services: Service[]) => {
		const off = hidden();
		const everyKind = Math.round(-map.getZoom()) <= SERVICES_MAX_LEVEL;
		for (const service of services) {
			if (off.includes(service.kind) || (!everyKind && !LANDMARK_KINDS.includes(service.kind))) continue;
			L.marker([service.y, service.x], {
				icon: iconOf(service.kind)
			})
				.bindTooltip(serviceName(service), { direction: 'top', offset: [0, -10] })
				.on('click', (e: L.LeafletMouseEvent) => {
					L.DomEvent.stopPropagation(e);
					onService(service);
				})
				.addTo(group);
		}
	};

	const refresh = () => {
		const level = Math.round(-map.getZoom());
		const current = generation;
		const span = meta.tileSize * 2 ** Math.max(level, meta.minLevel);
		const bounds = map.getBounds();
		for (let x = Math.floor(bounds.getWest() / span); x <= Math.floor(bounds.getEast() / span); x++) {
			for (let y = Math.floor(bounds.getSouth() / span); y <= Math.floor(bounds.getNorth() / span); y++) {
				const tile = { level: Math.max(level, meta.minLevel), x, y };
				const id = `${tile.level}/${x}/${y}`;
				if (loaded.has(id) || !inWorld(tile, meta.tileSize, meta.worldWidthMetres, meta.worldHeightMetres)) continue;
				loaded.add(id);

				call(`/v1/web-client/masters/${masterId}/map/s/${id}`)
					// A 404 is ground the master has not charted, so there is nothing to show there.
					.then((r) => (r.ok ? (r.json() as Promise<{ services: Service[] }>) : { services: [] }))
					.then((answer) => {
						if (current === generation) show(answer.services);
					})
					.catch(() => {
						if (current === generation) loaded.delete(id);
					});
			}
		}
	};

	const restart = () => {
		generation++;
		group.clearLayers();
		loaded.clear();
		refresh();
	};

	map.on('zoomend', restart);
	map.on('moveend', refresh);
	map.whenReady(refresh);
	return { group, restart };
}
