import L from 'leaflet';
import type { MapMarker } from '#lib/api/model.ts';
import { label } from './label';
import type { LayerSource } from './layerSource';
import { latLngsOf, MARKER_STYLES, markerName, markersToDraw } from './markerShapes';

/** How near the pointer has to come to a border to be told what it is, in pixels. */
const HOVER_WIDTH = 14;

/** The war zones, ward fields and borders on the tiles in view, as the master may see them. */
export function markersLayer(source: LayerSource): L.LayerGroup {
	const group = L.layerGroup();
	let shown = '';

	source.onChange(() => {
		const markers = markersToDraw(source.markers());
		const now = JSON.stringify(markers);
		if (now === shown) return;
		shown = now;

		group.clearLayers();
		for (const marker of markers) {
			const style = MARKER_STYLES[marker.style] ?? MARKER_STYLES.PROVINCE;
			const filled = style.fill > 0;
			shape(marker, { color: style.color, weight: style.weight, fill: filled, fillOpacity: style.fill, interactive: false }).addTo(group);
			// A wider one on top that cannot be seen takes the pointer. Leaflet passes a path's clicks on to the map.
			shape(marker, { opacity: 0, weight: HOVER_WIDTH, fill: filled, fillOpacity: 0, className: 'marker-hover' })
				.bindTooltip(label(markerName(marker)), { sticky: true })
				.addTo(group);
		}
	});
	return group;
}

function shape(marker: MapMarker, options: L.PathOptions): L.Path {
	return marker.radius != null && marker.east != null && marker.north != null
		? L.circle([marker.north, marker.east], { ...options, radius: marker.radius })
		: L.polygon(latLngsOf(marker.points ?? []), options);
}
