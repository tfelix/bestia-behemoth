import { getJson } from '#lib/api/client.ts';
import type { Recap } from '#lib/api/model.ts';
import { ownTale, pick, tale } from '#lib/tales.ts';

/** One picture of the recap: a line that appears on its own, or the title of a part. */
export type Scene = { kind: 'title' | 'tale' | 'own' | 'end'; text: string; note?: string };

const WORLD_TALES = 7;
const OWN_TALES = 6;

export const recapOf = (masterId: number) => getJson<Recap>(`/v1/web-client/masters/${masterId}/recap`);

/** The recap as a sequence of scenes. A different selection every time. */
export function scenes(recap: Recap, random: () => number = Math.random): Scene[] {
	const world = pick(recap.world, WORLD_TALES, random).flatMap((fact, turn) => tale(fact, turn) ?? []);
	const own = pick(recap.own, OWN_TALES, random).flatMap((fact) => ownTale(fact) ?? []);
	const fate = recap.saved ? 'It was called home in peace.' : 'It is gone, but its tales are not.';

	return [
		{ kind: 'title', text: recap.worldName ?? '', note: 'The tales of a world that was' },
		...world.map((text): Scene => ({ kind: 'tale', text })),
		...(own.length > 0 ? [{ kind: 'title', text: recap.masterName, note: 'And this is your own tale' } as Scene] : []),
		...own.map((text): Scene => ({ kind: 'own', text })),
		{ kind: 'end', text: `So lived ${recap.worldName}.`, note: fate }
	];
}
