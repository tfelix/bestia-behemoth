import L from 'leaflet';
import type { MapMeta, Place, Service } from '#lib/api/model.ts';
import { mapIcon } from '#lib/art.ts';
import { pixelOf, type Point } from './boxes';
import { label } from './label';
import { layOut, spotKey, type Layout } from './layout';
import type { LayerSource } from './layerSource';
import { ASCENT, TIERS, type Measure, type PlaceName } from './placeNames';
import { LINE_HEIGHT, REGIONS_FROM_LEVEL, type RegionName } from './regionNames';
import { SERVICE_ICON, type ServiceGroup } from './serviceGroups';
import { serviceKindName, serviceName } from './services';
import { SITE_ICON, siteKindName, type SiteSymbol } from './sites';
import { levelAt, tilesIn } from './tiles';

/** The widest a name may reach into the window from a place outside it, in pixels: those places are asked for too. */
const NAME_REACH = 96;

/** A tap on a small symbol still has to land, so it answers to a square of this size, in pixels. */
const MIN_TAP = 24;

/** Bottom up. Under Leaflet's own markers (600), which are the player's, and the regions under its shapes (400). */
const PANES = { regions: 350, sites: 560, services: 570, names: 580 } as const;

export type OverlayActions = {
	onPlace: (place: Place) => void;
	onService: (service: Service) => void;
	/** Several of a kind too close together for even the finest zoom. */
	onServices: (services: Service[]) => void;
};

/**
 * Names, site symbols, services and region names over the charted tiles, drawn where `layout.ts` finds room for
 * them. [hidden] says what the legend switched off; call [redraw] when it changes.
 */
export function overlayLayer(
	map: L.Map,
	meta: MapMeta,
	source: LayerSource,
	hidden: () => readonly string[],
	actions: OverlayActions
): { redraw: () => void } {
	for (const [name, zIndex] of Object.entries(PANES)) map.createPane(name).style.zIndex = String(zIndex);
	const drawn = new Drawn(map);
	// The map has no bounds before its first view, nor after it was taken down.
	let hasView = false;

	const draw = () => {
		if (!hasView) return;
		const zoom = map.getZoom();
		const known = { places: source.places(), services: source.services(), regions: source.regionNames() };
		const layout = layOut(known, zoom, hidden(), measure);
		drawn.show(zoom, markersOf(layout, map, actions));
	};

	const look = () => {
		hasView = true;
		const zoom = map.getZoom();
		const level = levelAt(zoom, meta);
		const margin = NAME_REACH / 2 ** zoom;
		const bounds = map.getBounds();
		const view = { west: bounds.getWest() - margin, south: bounds.getSouth() - margin, east: bounds.getEast() + margin, north: bounds.getNorth() + margin };
		source.look(tilesIn(view, level, meta));
		if (level >= REGIONS_FROM_LEVEL) source.lookAtRegions();
		draw();
	};

	source.onChange(draw);
	// Fired after every zoom as well.
	map.on('moveend', look);
	map.whenReady(look);
	map.on('unload', () => (hasView = false));
	// Names are measured in this font, so they are laid out again once it is there.
	void document.fonts.load(fontOf(16)).then(() => {
		widths.clear();
		draw();
	});
	return { redraw: draw };
}

type Spot = { at: Point; make: (at: L.LatLng) => L.Marker };

/** The markers on the map by what they show, so that a redraw touches only what changed. */
class Drawn {
	private readonly markers = new Map<string, L.Marker>();

	constructor(private readonly map: L.Map) {}

	/** Shows [spots] near the window; those further away would only slow a zoom down. */
	show(zoom: number, spots: Map<string, Spot>): void {
		const scale = 2 ** zoom;
		const near = this.map.getBounds().pad(1);
		const wanted = new Map<string, L.Marker>();
		for (const [what, { at, make }] of spots) {
			const latLng = L.latLng(-at.y / scale, at.x / scale);
			if (!near.contains(latLng)) continue;
			const key = `${what}@${zoom}/${Math.round(at.x)}/${Math.round(at.y)}`;
			wanted.set(key, this.markers.get(key) ?? make(latLng));
		}

		for (const [key, marker] of this.markers) if (!wanted.has(key)) marker.remove();
		for (const [key, marker] of wanted) if (!this.markers.has(key)) marker.addTo(this.map);
		this.markers.clear();
		for (const [key, marker] of wanted) this.markers.set(key, marker);
	}
}

function markersOf(layout: Layout, map: L.Map, actions: OverlayActions): Map<string, Spot> {
	const spots = new Map<string, Spot>();
	const openPlace = (place: Place) => () => actions.onPlace(place);

	for (const place of layout.symbols) {
		spots.set(spotKey('symbol', place), { at: pixelOf(place, map.getZoom()), make: (latLng) => tapped(symbolMarker(latLng, place), openPlace(place)) });
	}
	for (const name of layout.names) {
		spots.set(spotKey('name', name.place), { at: name.at, make: (latLng) => tapped(nameMarker(latLng, name), openPlace(name.place)) });
	}
	for (const site of layout.sites) {
		spots.set(spotKey('site', site.place), { at: site.at, make: (latLng) => tapped(siteMarker(latLng, site), openPlace(site.place)) });
	}
	for (const group of layout.services) {
		spots.set(spotKey('service', group.members), { at: group.at, make: (latLng) => tapped(serviceMarker(latLng, group), () => openGroup(map, group, actions)) });
	}
	for (const name of layout.regions) {
		spots.set(spotKey('region', name.region), { at: name.at, make: (latLng) => regionMarker(latLng, name) });
	}
	return spots;
}

function openGroup(map: L.Map, { members }: ServiceGroup, actions: OverlayActions): void {
	if (members.length === 1) {
		actions.onService(members[0]);
		return;
	}
	if (map.getZoom() >= map.getMaxZoom()) {
		actions.onServices(members);
		return;
	}
	const bounds = L.latLngBounds(members.map((it) => [it.y, it.x]));
	map.setView(bounds.getCenter(), Math.max(map.getZoom() + 1, map.getBoundsZoom(bounds.pad(0.2))));
}

/** The answer to a tap on [marker], which the map under it does not hear of. */
function tapped(marker: L.Marker, run: () => void): L.Marker {
	return marker.on('click', (e: L.LeafletMouseEvent) => {
		L.DomEvent.stopPropagation(e);
		run();
	});
}

function symbolMarker(at: L.LatLng, place: Place): L.Marker {
	const size = Math.max(MIN_TAP, 2 * (TIERS[place.tier ?? '']?.radius ?? 0));
	return L.marker(at, { pane: 'sites', icon: L.divIcon({ className: '', iconSize: [size, size] }) }).bindTooltip(label(titleOf(place)), {
		direction: 'top',
		offset: [0, -size / 2]
	});
}

function nameMarker(at: L.LatLng, { place, text, size, lift }: PlaceName): L.Marker {
	const span = element('span', text);
	span.style.fontSize = `${size}px`;
	span.style.top = `${-lift - ASCENT * size}px`;
	return L.marker(at, { pane: 'names', icon: L.divIcon({ className: 'place-name', html: span, iconSize: [0, 0] }) }).bindTooltip(label(titleOf(place)), {
		direction: 'top',
		offset: [0, -lift - size]
	});
}

function siteMarker(at: L.LatLng, { place }: SiteSymbol): L.Marker {
	const icon = picture(mapIcon(`site_${place.kind.toLowerCase()}`) ?? mapIcon('site_poi'));
	icon.style.width = `${SITE_ICON}px`;
	return L.marker(at, {
		pane: 'sites',
		icon: L.divIcon({ className: 'site', html: icon, iconSize: [MIN_TAP, MIN_TAP] })
	}).bindTooltip(label(titleOf(place)), { direction: 'top', offset: [0, -SITE_ICON / 2] });
}

function serviceMarker(at: L.LatLng, { kind, members }: ServiceGroup): L.Marker {
	const icon = document.createElement('div');
	const url = mapIcon(`service_${kind.toLowerCase()}`);
	// A plain coin for a kind the world has added since this build.
	icon.append(url ? picture(url) : element('span', ''));
	if (members.length > 1) icon.append(element('b', String(members.length)));

	const several = `${members.length} × ${serviceKindName(kind)}`;
	return L.marker(at, {
		pane: 'services',
		icon: L.divIcon({ className: 'service', html: icon, iconSize: [SERVICE_ICON, SERVICE_ICON] })
	}).bindTooltip(label(members.length > 1 ? several : serviceName(members[0])), { direction: 'top', offset: [0, -10] });
}

function regionMarker(at: L.LatLng, { region, lines, size, tracking }: RegionName): L.Marker {
	const block = document.createElement('div');
	block.className = 'lines';
	block.append(...lines.map((line) => element('div', line)));
	block.style.fontSize = `${size}px`;
	block.style.lineHeight = String(LINE_HEIGHT);
	block.style.letterSpacing = `${tracking}px`;
	// The space behind the last letter is not seen, so it is not centred with the line either.
	block.style.marginLeft = `${tracking / 2}px`;
	const className = region.water ? 'region-name water' : 'region-name';
	return L.marker(at, { pane: 'regions', interactive: false, keyboard: false, icon: L.divIcon({ className, html: block, iconSize: [0, 0] }) });
}

function titleOf(place: Place): string {
	const kind = place.tier ? place.tier.toLowerCase() : siteKindName(place).toLowerCase();
	return place.name ? `${place.name} · ${kind}` : siteKindName(place);
}

function picture(url: string | undefined): HTMLImageElement {
	return Object.assign(document.createElement('img'), { src: url ?? '', alt: '' });
}

function element(tag: string, text: string): HTMLElement {
	return Object.assign(document.createElement(tag), { textContent: text });
}

const widths = new Map<string, number>();
let pen: CanvasRenderingContext2D | null = null;

const measure: Measure = (text, size) => {
	let width = widths.get(text);
	if (width === undefined) {
		pen ??= document.createElement('canvas').getContext('2d');
		if (!pen) return text.length * size * 0.7;
		pen.font = fontOf(MEASURED_AT);
		width = pen.measureText(text).width / MEASURED_AT;
		widths.set(text, width);
	}
	return width * size;
};

const MEASURED_AT = 32;

function fontOf(size: number): string {
	return `600 ${size}px Cinzel`;
}
