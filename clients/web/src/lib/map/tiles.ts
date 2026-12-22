import type { MapMeta } from '#lib/api/model.ts';

/**
 * The server's tile addressing, as the game client's map_view.gd uses it. Level n is 2^n metres per pixel; a
 * tile spans `tileSize * 2^n` metres, and tile (x, y) covers east [x·span, (x+1)·span) and north
 * [y·span, (y+1)·span), drawn north up.
 *
 * The map is shown in Leaflet's CRS.Simple with latitude = north metres and longitude = east metres. Leaflet's
 * zoom z is then 2^z pixels per metre, so level n is zoom -n, and Leaflet counts tile rows downwards from the
 * equator, so its row j is the server's row -j-1.
 */
export type ServerTile = { level: number; x: number; y: number };

/** A part of the world in metres. */
export type Extent = { west: number; south: number; east: number; north: number };

type World = Pick<MapMeta, 'tileSize' | 'minLevel' | 'maxLevel' | 'worldWidthMetres' | 'worldHeightMetres'>;

export function serverTileOf(leaflet: { x: number; y: number; z: number }): ServerTile {
	// `0 - z` rather than `-z`, which is -0 at zoom 0.
	return { level: 0 - leaflet.z, x: leaflet.x, y: -leaflet.y - 1 };
}

/** The server path of a tile's picture. Browsers may keep one for a year, so the path names the world it shows. */
export function picturePath(masterId: number, tile: ServerTile, worldMapVersion: string): string {
	return `/v1/web-client/masters/${masterId}/map/t/${tile.level}/${tile.x}/${tile.y}.png?v=${encodeURIComponent(worldMapVersion)}`;
}

export function spanMetres(level: number, tileSize: number): number {
	return tileSize * 2 ** level;
}

/** Whether [tile] lies inside a world of the given size; outside it there is nothing to ask for. */
export function inWorld(tile: ServerTile, tileSize: number, widthMetres: number, heightMetres: number): boolean {
	const span = spanMetres(tile.level, tileSize);
	return tile.x >= 0 && tile.y >= 0 && tile.x * span < widthMetres && tile.y * span < heightMetres;
}

/** The level whose tiles Leaflet shows at [zoom]; past the finest one they are magnified. */
export function levelAt(zoom: number, meta: World): number {
	return Math.min(Math.max(Math.round(0 - zoom), meta.minLevel), meta.maxLevel);
}

/** The tiles that cover [view], in reading order, so the same view always asks for the same list. */
export function tilesIn(view: Extent, level: number, meta: World): ServerTile[] {
	const span = spanMetres(level, meta.tileSize);
	const tiles: ServerTile[] = [];
	for (let y = Math.floor(view.south / span); y <= Math.floor(view.north / span); y++) {
		for (let x = Math.floor(view.west / span); x <= Math.floor(view.east / span); x++) {
			const tile = { level, x, y };
			if (inWorld(tile, meta.tileSize, meta.worldWidthMetres, meta.worldHeightMetres)) tiles.push(tile);
		}
	}
	return tiles;
}
