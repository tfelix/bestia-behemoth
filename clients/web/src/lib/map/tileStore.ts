import type { LayerTile } from '#lib/api/model.ts';
import type { ServerTile } from './tiles';

/** As many tiles as the server answers in one request. */
export const MAX_TILES = 64;

/** How long an answer is trusted before its tiles are asked about again, when they are in view. */
const FRESH_MILLIS = 60_000;

/** Tiles kept; past it the one answered longest ago goes first. */
const CAPACITY = 2000;

/** One request: its tiles, and the ETag the server may answer with "still the same", where there is one. */
export type Batch = { tiles: ServerTile[]; list: string; etag: string | null };

type Answer = { list: string; etag: string | null };
type Held = { level: number; tile: LayerTile; from: Answer; at: number };

/** What the map knows of the tiles it asked about, and which of the tiles in view have to be asked about next. */
export class TileStore {
	private readonly held = new Map<string, Held>();

	constructor(
		private readonly now: () => number = Date.now,
		private readonly freshMillis = FRESH_MILLIS,
		private readonly capacity = CAPACITY
	) {}

	has(tile: ServerTile): boolean {
		return this.held.has(keyOf(tile));
	}

	at(level: number): LayerTile[] {
		return [...this.held.values()].filter((it) => it.level === level).map((it) => it.tile);
	}

	/** The requests that bring [wanted] up to date, without the tiles for which [asked] is true. */
	due(wanted: ServerTile[], asked: (tile: ServerTile) => boolean = () => false): Batch[] {
		const missing = wanted.filter((tile) => !this.isFresh(tile) && !asked(tile));
		const batches: Batch[] = [];
		for (let i = 0; i < missing.length; i += MAX_TILES) {
			const tiles = missing.slice(i, i + MAX_TILES);
			const list = tiles.map((tile) => `${tile.x}.${tile.y}`).join(',');
			batches.push({ tiles, list, etag: this.etagOf(tiles, list) });
		}
		return batches;
	}

	store(batch: Batch, tiles: LayerTile[], etag: string | null): void {
		const level = batch.tiles[0].level;
		const from = { list: batch.list, etag };
		for (const tile of tiles) this.keep({ level, tile, from, at: this.now() });
	}

	/** The server says nothing of [batch] changed. */
	confirm(batch: Batch): void {
		for (const tile of batch.tiles) {
			const held = this.held.get(keyOf(tile));
			if (held) this.keep({ ...held, at: this.now() });
		}
	}

	/** Nothing held is trusted any more; it is still shown until the new answers come. */
	expire(): void {
		for (const held of this.held.values()) held.at = -Infinity;
	}

	private isFresh(tile: ServerTile): boolean {
		const held = this.held.get(keyOf(tile));
		return held !== undefined && this.now() - held.at < this.freshMillis;
	}

	/** An ETag speaks for one whole answer, so it only holds while every tile of it is as that answer left it. */
	private etagOf(tiles: ServerTile[], list: string): string | null {
		const from = this.held.get(keyOf(tiles[0]))?.from;
		if (from?.list !== list) return null;
		return tiles.every((tile) => this.held.get(keyOf(tile))?.from === from) ? from.etag : null;
	}

	private keep(held: Held): void {
		const key = keyOf({ level: held.level, x: held.tile.x, y: held.tile.y });
		// Taken out first, so the map's own order is the order of the answers.
		this.held.delete(key);
		this.held.set(key, held);
		if (this.held.size > this.capacity) this.held.delete(this.held.keys().next().value!);
	}
}

function keyOf(tile: ServerTile): string {
	return `${tile.level}/${tile.x}/${tile.y}`;
}
