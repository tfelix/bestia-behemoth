import type { Service } from '#lib/api/model.ts';
import { boxAround, overlap, pixelOf, type Point, type Taken } from './boxes';

/** Edge of a service icon in pixels. */
export const SERVICE_ICON = 24;

/** Places players travel to from afar: listed at every zoom, and always on their own and on their spot. */
const LANDMARK_KINDS: readonly string[] = ['EMPYRITE_SEED', 'STRONGHOLD', 'WORLD_EVENT', 'ATONEMENT_SHRINE'];

/** How far the count of a group stands out beyond its icon, in pixels. */
const BADGE = 3;

/** How far an icon may stand from its spot to keep clear of the others, in pixels. */
const REACH = 60;

/** One icon: a service, or several of one kind whose icons would cover each other. */
export type ServiceGroup = { kind: string; members: Service[]; at: Point };

/** Where the icons of [services] stand at [zoom]: one per service where there is room, otherwise grouped by kind. */
export function placeServices(services: Service[], zoom: number, taken: Taken): ServiceGroup[] {
	const alone = [...services]
		.sort((a, b) => (a.id < b.id ? -1 : 1))
		.map((service) => ({ kind: service.kind, members: [service], at: pixelOf(service, zoom) }));

	const landmarks = alone.filter((it) => LANDMARK_KINDS.includes(it.kind));
	const kinds = new Set(alone.map((it) => it.kind).filter((kind) => !LANDMARK_KINDS.includes(kind)));
	const groups = [...kinds].flatMap((kind) => merged(alone.filter((it) => it.kind === kind)));
	// A single shop keeps its spot before a group does, which stands in the middle of several anyway.
	groups.sort((a, b) => a.members.length - b.members.length || (a.members[0].id < b.members[0].id ? -1 : 1));

	for (const landmark of landmarks) taken.claim(boxAround(landmark.at, SERVICE_ICON));
	for (const group of groups) {
		const size = group.members.length > 1 ? SERVICE_ICON + BADGE : SERVICE_ICON;
		group.at = taken.freeSpot(group.at, REACH, size) ?? group.at;
		taken.claim(boxAround(group.at, size));
	}
	return [...landmarks, ...groups];
}

/** [groups] of one kind, joined until no two icons touch. */
function merged(groups: ServiceGroup[]): ServiceGroup[] {
	const result: ServiceGroup[] = [];
	for (const group of groups) {
		const near = result.findIndex((it) => overlap(boxAround(it.at, SERVICE_ICON), boxAround(group.at, SERVICE_ICON)));
		if (near < 0) result.push(group);
		else result[near] = join(result[near], group);
	}
	return result.length === groups.length ? result : merged(result);
}

/** Both as one, in the middle of all their members. */
function join(a: ServiceGroup, b: ServiceGroup): ServiceGroup {
	const members = [...a.members, ...b.members];
	const weight = b.members.length / members.length;
	return { kind: a.kind, members, at: { x: a.at.x + (b.at.x - a.at.x) * weight, y: a.at.y + (b.at.y - a.at.y) * weight } };
}
