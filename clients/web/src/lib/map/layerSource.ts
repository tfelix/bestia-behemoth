import { call } from '#lib/api/client.ts';
import type { Layers, MapMarker, MapMeta, Place, Region, Regions, Service } from '#lib/api/model.ts';
import { askPatiently } from './retry';
import { spanMetres, type ServerTile } from './tiles';
import { TileStore, type Batch } from './tileStore';

type Ask = (path: string, init: RequestInit) => Promise<Response>;

/**
 * Everything drawn over the map's pictures - places, services, markers and the names of the country - for all the
 * layers that draw it. It asks for what is in view and not known yet, and calls its listeners when answers come.
 */
export class LayerSource {
	private readonly listeners = new Set<() => void>();
	private readonly asking = new Map<Batch, AbortController>();
	private wanted: ServerTile[] = [];
	private previousLevel: number | null = null;
	private revision = 0;

	private regions: Region[] = [];
	private regionsTag: string | null = null;
	private regionsWanted = false;
	private regionsFresh = false;
	private regionsRequest: AbortController | null = null;

	constructor(
		/** Such as `/v1/web-client/masters/5/map`. */
		private readonly path: string,
		private readonly meta: Pick<MapMeta, 'tileSize'>,
		private readonly ask: Ask = call,
		private readonly tiles = new TileStore()
	) {}

	/** Calls [listener] whenever something new is known, and when the view goes to another level's tiles. */
	onChange(listener: () => void): void {
		this.listeners.add(listener);
	}

	/** Asks for what is not known of [tiles], which are all of one level, and gives up on what has left the view. */
	look(tiles: ServerTile[]): void {
		const level = this.wanted[0]?.level;
		const isOtherLevel = level !== undefined && tiles.length > 0 && tiles[0].level !== level;
		if (isOtherLevel) this.previousLevel = level;
		this.wanted = tiles;

		for (const [batch, request] of this.asking) {
			if (!batch.tiles.some((tile) => this.isWanted(tile))) this.drop(batch, request);
		}
		const isAsked = (tile: ServerTile) => [...this.asking.keys()].some((batch) => batch.tiles.some((it) => same(it, tile)));
		for (const batch of this.tiles.due(tiles, isAsked)) void this.fetch(batch);
		// Where every tile is known already, no answer would say so.
		if (isOtherLevel) this.tell();
	}

	/** Asks again for what never came or has grown old, for a view that nobody moves. */
	refresh(): void {
		this.look(this.wanted);
		if (this.regionsWanted) this.lookAtRegions();
	}

	/** Asks for the names of the country, once per state of the master's charts. */
	lookAtRegions(): void {
		this.regionsWanted = true;
		if (!this.regionsFresh && this.regionsRequest === null) void this.fetchRegions();
	}

	chartsChanged(): void {
		this.regionsRequest?.abort();
		this.regionsRequest = null;
		this.regionsFresh = false;
		if (this.regionsWanted) this.lookAtRegions();
		this.lookAgain();
	}

	/** [revision] is the one a `MapMarkersChanged` event names. */
	markersChanged(revision: number): void {
		this.revision = Math.max(this.revision, revision);
		this.lookAgain();
	}

	close(): void {
		this.listeners.clear();
		this.regionsRequest?.abort();
		for (const [batch, request] of this.asking) this.drop(batch, request);
	}

	/** A tile still on its way shows what the level looked at before knew of it, so names do not blink at a zoom. */
	places(): Place[] {
		const open = this.unanswered();
		const known = this.tiles.at(this.level).flatMap((tile) => tile.places);
		if (open.length === 0 || this.previousLevel === null) return known;

		const lent = this.tiles.at(this.previousLevel).flatMap((tile) => tile.places);
		return [...known, ...lent.filter((place) => open.some((tile) => this.contains(tile, place)))];
	}

	services(): Service[] {
		return this.tiles.at(this.level).flatMap((tile) => tile.services);
	}

	/** By tile, so a marker that touches several comes several times. */
	markers(): MapMarker[][] {
		const lent = this.unanswered().length > 0 && this.previousLevel !== null ? this.tiles.at(this.previousLevel) : [];
		return [...lent, ...this.tiles.at(this.level)].map((tile) => tile.markers);
	}

	regionNames(): Region[] {
		return this.regions;
	}

	private get level(): number {
		return this.wanted[0]?.level ?? 0;
	}

	private unanswered(): ServerTile[] {
		return this.wanted.filter((tile) => !this.tiles.has(tile));
	}

	private isWanted(tile: ServerTile): boolean {
		return this.wanted.some((it) => same(it, tile));
	}

	private contains(tile: ServerTile, place: Place): boolean {
		const span = spanMetres(tile.level, this.meta.tileSize);
		return Math.floor(place.x / span) === tile.x && Math.floor(place.y / span) === tile.y;
	}

	/** What is on its way may be older than the change, so it is asked for again as well. */
	private lookAgain(): void {
		this.tiles.expire();
		for (const [batch, request] of this.asking) this.drop(batch, request);
		this.look(this.wanted);
	}

	private drop(batch: Batch, request: AbortController): void {
		request.abort();
		this.asking.delete(batch);
	}

	private async fetch(batch: Batch): Promise<void> {
		const request = new AbortController();
		this.asking.set(batch, request);

		const rev = this.revision > 0 ? `&rev=${this.revision}` : '';
		const path = `${this.path}/layers/${batch.tiles[0].level}?tiles=${batch.list}${rev}`;
		const changed = await this.fetchTagged<Layers>(path, batch.etag, request.signal, (answer, etag) =>
			answer === null ? this.tiles.confirm(batch) : this.tiles.store(batch, answer.tiles, etag)
		);

		this.asking.delete(batch);
		if (changed) this.tell();
	}

	private async fetchRegions(): Promise<void> {
		const request = new AbortController();
		this.regionsRequest = request;
		const changed = await this.fetchTagged<Regions>(`${this.path}/regions`, this.regionsTag, request.signal, (answer, etag) => {
			this.regionsFresh = true;
			if (answer === null) return;
			this.regions = answer.regions;
			this.regionsTag = etag;
		});
		if (this.regionsRequest === request) this.regionsRequest = null;
		if (changed) this.tell();
	}

	/** Gives [take] the answer, or null when [etag] still holds; true when there was a new one. A failure is neither. */
	private async fetchTagged<T>(path: string, etag: string | null, signal: AbortSignal, take: (answer: T | null, etag: string | null) => void): Promise<boolean> {
		const headers: Record<string, string> = etag ? { 'If-None-Match': etag } : {};
		const changed = await askPatiently(
			() => this.ask(path, { signal, headers }),
			async (response) => {
				if (response.status !== 304 && !response.ok) return false;
				const answer = response.status === 304 ? null : ((await response.json()) as T);
				if (signal.aborted) return false;
				take(answer, response.headers.get('ETag'));
				return answer !== null;
			},
			signal
		);
		return changed ?? false;
	}

	private tell(): void {
		for (const listener of this.listeners) listener();
	}
}

function same(a: ServerTile, b: ServerTile): boolean {
	return a.level === b.level && a.x === b.x && a.y === b.y;
}
