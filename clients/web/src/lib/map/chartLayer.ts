import L from 'leaflet';
import { call } from '#lib/api/client.ts';
import type { MapMeta } from '#lib/api/model.ts';
import type { ChartCache } from './chartCache';
import { askPatiently } from './retry';
import { inWorld, picturePath, serverTileOf, type ServerTile } from './tiles';
import { zoomsOf } from './zoomSteps';

/**
 * The master's charted map as a Leaflet layer, or an overlay drawn on the same tiles. Tiles are fetched with the
 * session's token, so they cannot be plain <img> URLs. Every request is spent from the account's budget, so a
 * tile already fetched is taken from the [cache], a failure that may pass (over budget, a busy world) is asked
 * again, and a tile that has left the view stops being asked for. Only a 404 is uncharted ground, drawn as fog.
 */
export class ChartLayer extends L.GridLayer {
	private readonly urls = new Map<string, string>();
	private readonly requests = new Map<string, AbortController>();
	/** For each tile in view whose answer never came, what asks for it again. */
	private readonly missing = new Map<string, () => void>();

	constructor(
		/** The server path of a tile, such as `/v1/web-client/masters/5/map/t/3/1/2.png`. */
		private readonly pathOf: (tile: ServerTile) => string,
		private readonly meta: MapMeta,
		private readonly cache: ChartCache
	) {
		// A layer has a zoom range of its own, 0 and up by default, and this map lives at negative zooms.
		super({
			tileSize: meta.tileSize,
			minZoom: -meta.maxLevel,
			maxZoom: zoomsOf(meta).at(-1),
			minNativeZoom: -meta.maxLevel,
			maxNativeZoom: 0 - meta.minLevel,
			// Ask once the view has settled, not on every frame of a drag or a zoom: most of what is asked for
			// mid-gesture is out of view a moment later.
			updateWhenIdle: true,
			updateWhenZooming: false
		});
		this.on('tileunload', (event: L.TileEvent) => this.release(event.coords));

		// The charts changed: the tiles of the view are asked for again, and the cache has just been emptied.
		let unsubscribe: (() => void) | null = null;
		this.on('add', () => (unsubscribe = this.cache.onClear(() => this.redraw())));
		this.on('remove', () => unsubscribe?.());
	}

	protected createTile(coords: L.Coords, done: L.DoneCallback): HTMLElement {
		const img = document.createElement('img');
		img.alt = '';
		img.className = 'chart-tile';
		const tile = serverTileOf(coords);

		if (!inWorld(tile, this.meta.tileSize, this.meta.worldWidthMetres, this.meta.worldHeightMetres)) {
			img.classList.add('fog');
			queueMicrotask(() => done(undefined, img));
			return img;
		}

		const request = new AbortController();
		this.requests.set(key(coords), request);
		void this.fetchTile(tile, coords, img, request.signal).then(() => done(undefined, img));
		return img;
	}

	private async fetchTile(tile: ServerTile, coords: L.Coords, img: HTMLImageElement, signal: AbortSignal): Promise<void> {
		const path = this.pathOf(tile);

		const known = this.cache.tiles.get(path);
		if (known !== undefined) {
			this.show(img, coords, known);
			return;
		}

		const blob = await askPatiently(
			() => call(path, { signal }),
			(response) => bytesOf(response),
			signal
		);
		// Undefined after a failure that may pass, which is neither kept nor drawn as fog.
		if (blob === undefined) {
			if (!signal.aborted) this.missing.set(key(coords), () => void this.fetchTile(tile, coords, img, signal));
			return;
		}
		this.cache.tiles.set(path, blob);
		// Gone from the view while the bytes came in: nobody would revoke a URL made now.
		if (!signal.aborted) this.show(img, coords, blob);
	}

	/** Asks again for the tiles in view whose answer never came, which nothing else does while the view stays. */
	fetchMissing(): void {
		const again = [...this.missing.values()];
		this.missing.clear();
		for (const fetch of again) fetch();
	}

	/** The tile's bytes, or null for ground that is not charted. */
	private show(img: HTMLImageElement, coords: L.Coords, blob: Blob | null): void {
		if (blob === null) {
			img.classList.add('fog');
			return;
		}
		const url = URL.createObjectURL(blob);
		this.urls.set(key(coords), url);
		img.src = url;
	}

	private release(coords: L.Coords): void {
		this.requests.get(key(coords))?.abort();
		this.requests.delete(key(coords));
		this.missing.delete(key(coords));
		const url = this.urls.get(key(coords));
		if (url) URL.revokeObjectURL(url);
		this.urls.delete(key(coords));
	}
}

export function chartLayer(masterId: number, meta: MapMeta, cache: ChartCache): ChartLayer {
	return new ChartLayer((t) => picturePath(masterId, t, meta.worldMapVersion), meta, cache);
}

/** Where a species the master has seen lives, over the charted tiles. Uncharted ground stays empty. */
export function habitatLayer(masterId: number, speciesId: number, meta: MapMeta, cache: ChartCache): ChartLayer {
	const layer = new ChartLayer(
		(t) => `/v1/web-client/masters/${masterId}/map/h/${speciesId}/${t.level}/${t.x}/${t.y}.png`,
		meta,
		cache
	);
	return layer.setZIndex(2);
}

/** The picture, null for ground that is not charted, or undefined for any other answer. */
async function bytesOf(response: Response): Promise<Blob | null | undefined> {
	if (response.ok) return response.blob();
	return response.status === 404 ? null : undefined;
}

function key(coords: L.Coords): string {
	return `${coords.z}/${coords.x}/${coords.y}`;
}
