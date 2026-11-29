import type { Bestia, BestiaPlace } from '#lib/api/model.ts';
import { carries, draftOf } from '#lib/orders.ts';

/** A carrier's route as the map draws it. [to] is null for the guild storage, whose spot the app does not know. */
export type CarryRoute = { from: BestiaPlace; to: BestiaPlace | null };

/** The route [bestia] carries along, or null when it carries nothing or its From chest is gone. */
export function carryRouteOf(bestia: Bestia, chests: BestiaPlace[]): CarryRoute | null {
	if (!carries(draftOf(bestia))) return null;
	const route = bestia.route;
	const from = chests.find((chest) => chest.id === route.fromPlaceId);
	if (!from) return null;
	if (route.toGuildStorage) return { from, to: null };
	const to = chests.find((chest) => chest.id === route.toPlaceId);
	return to ? { from, to } : null;
}

/** The screen angle from [from] to [to] in degrees, clockwise from east, as CSS rotates. North is up on the map. */
export function headingOf(from: BestiaPlace, to: BestiaPlace): number {
	return (Math.atan2(from.northMetres - to.northMetres, to.eastMetres - from.eastMetres) * 180) / Math.PI;
}
