import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { WordFilter } from './wordFilter';

const shared = (path: string) => readFileSync(new URL(`../../../../libs/shared/src/${path}`, import.meta.url), 'utf8');
const list = (name: string) => shared(`main/resources/wordfilter/${name}.txt`);

const filter = new WordFilter({
	contains: list('contains'),
	words: list('words'),
	allow: list('allow'),
	reserved: list('reserved')
});

/** The same cases the server's WordFilterTest runs, so the app masks what the server would refuse. */
const vectors: {
	names: { allowed: string[]; refused: string[] };
	chat: { text: string; shown: string }[];
} = JSON.parse(shared('test/resources/wordfilter-vectors.json'));

describe('WordFilter', () => {
	it.each(vectors.names.allowed)('allows the name %j', (name) => {
		expect(filter.allowsName(name)).toBe(true);
	});

	it.each(vectors.names.refused)('refuses the name %j', (name) => {
		expect(filter.allowsName(name)).toBe(false);
	});

	it.each(vectors.chat)('masks $text', ({ text, shown }) => {
		expect(filter.mask(text)).toBe(shown);
	});
});
