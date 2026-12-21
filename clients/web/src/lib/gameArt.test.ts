import { existsSync, readFileSync, statSync } from 'node:fs';
import { expect, test } from 'vitest';
import { artFile, readGameArt } from '../../gameArt.ts';

const SERVER = new URL('../../../../servers/zone-server/src/main/resources/', import.meta.url);
const art = readGameArt();

test('every item the server knows has an icon', () => {
	const identifiers = [...readFileSync(new URL('items.yml', SERVER), 'utf8').matchAll(/^\s*(?:- )?item-db-name:\s*"?([\w-]+)/gm)].map((m) => m[1]);

	expect(identifiers.length).toBeGreaterThan(1000);
	expect(identifiers.filter((it) => !(it.toLowerCase() in art.items))).toEqual([]);
});

test('every picture exists and is small enough for a phone', () => {
	const icons = [...Object.values(art.items), ...Object.values(art.skills).map((it) => it.icon)];
	const portraits = Object.values(art.portraits);

	expect([...icons, ...portraits].filter((it) => !existsSync(artFile(it)))).toEqual([]);
	expect([...new Set(icons)].filter((it) => statSync(artFile(it)).size > 32_000)).toEqual([]);
	expect(portraits.filter((it) => statSync(artFile(it)).size > 200_000)).toEqual([]);
});

test('a species is found by the identifier the server sends', () => {
	expect(art.portraits.blob).toBe('Game/Bestia/DB/1_blob.jpg');
});
