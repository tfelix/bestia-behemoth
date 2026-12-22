import { describe, expect, it } from 'vitest';
import { mapIcon } from '#lib/art.ts';
import { SITE_GROUPS, siteKindName } from './sites';

describe('sites', () => {
	it('have a picture each', () => {
		const without = SITE_GROUPS.flatMap((group) => group.kinds).filter((kind) => mapIcon(`site_${kind.toLowerCase()}`) === undefined);
		expect(without).toEqual([]);
	});

	it('are called by their kind, a point of interest by what it is', () => {
		expect(siteKindName({ kind: 'ASH_RUIN' })).toBe('Ash ruin');
		expect(siteKindName({ kind: 'POI' })).toBe('Point of interest');
		expect(siteKindName({ kind: 'POI', poi: 'STANDING_STONES' })).toBe('Standing stones');
	});
});
