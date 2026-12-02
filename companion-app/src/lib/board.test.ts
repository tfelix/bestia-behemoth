import { describe, expect, it, vi } from 'vitest';

vi.mock('virtual:bestia-names', () => ({
	default: {
		QUEST_DELIVER_TITLE: 'Deliver {amount} {item}',
		QUEST_BOUNTY_SPECIES_TITLE: 'Hunt {amount} {species} around {town}',
		IRON_ORE: 'Iron Ore',
		BESTIA_WOLF: 'Wolf'
	}
}));

const { commissionTitle, commissionRefusal, routeLink, routeTarget } = await import('./board.ts');

describe('commissionTitle', () => {
	it('fills the template with item and species names', () => {
		expect(commissionTitle('QUEST_DELIVER_TITLE', { amount: '40', item: 'item:iron_ore' })).toBe('Deliver 40 Iron Ore');
		expect(commissionTitle('QUEST_BOUNTY_SPECIES_TITLE', { amount: '20', species: 'species:wolf', town: 'Ashfen' })).toBe(
			'Hunt 20 Wolf around Ashfen'
		);
	});

	it('keeps a key it does not know and a placeholder without an argument', () => {
		expect(commissionTitle('QUEST_NEW_TITLE', {})).toBe('QUEST_NEW_TITLE');
		expect(commissionTitle('QUEST_DELIVER_TITLE', { amount: '3' })).toBe('Deliver 3 {item}');
	});
});

describe('commissionRefusal', () => {
	it('words the refusals the board gives', () => {
		expect(commissionRefusal(402)).toContain('too little gold');
		expect(commissionRefusal(500)).toBeNull();
	});
});

describe('route links', () => {
	it('hand the destination to the map and back', () => {
		const link = routeLink(5, 77, 1200.5, -300, 'Ashfen');
		const query = new URL(link, 'http://app').searchParams;

		expect(query.get('bestia')).toBe('77');
		expect(routeTarget(query.get('to'))).toEqual({ eastMetres: 1200.5, northMetres: -300 });
		expect(routeTarget(null)).toBeNull();
	});
});
