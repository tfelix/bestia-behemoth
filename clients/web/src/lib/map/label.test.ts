import { readdirSync, readFileSync } from 'node:fs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { label } from './label';

class FakeElement {
	textContent = '';
	children: FakeElement[] = [];

	constructor(readonly tag: string) {}

	append(...children: FakeElement[]) {
		this.children.push(...children);
	}
}

describe('label', () => {
	afterEach(() => void vi.unstubAllGlobals());

	it('holds names as text', () => {
		vi.stubGlobal('document', { createElement: (tag: string) => new FakeElement(tag) });

		expect(label('Salt & <Stone>')).toMatchObject({ tag: 'div', textContent: 'Salt & <Stone>', children: [] });
		expect(label('North <chest>', ['Rex <carries>'])).toMatchObject({
			children: [
				{ tag: 'strong', textContent: 'North <chest>' },
				{ tag: 'div', textContent: 'Rex <carries>' }
			]
		});
	});

	it('is what every tooltip in the app is made of', () => {
		const src = new URL('../../', import.meta.url);
		const files = readdirSync(src, { recursive: true, encoding: 'utf8' }).filter((it) => /\.(ts|svelte)$/.test(it) && !it.endsWith('.test.ts'));
		const calls = files.flatMap((it) => [...readFileSync(new URL(it.replaceAll('\\', '/'), src), 'utf8').matchAll(/\.(?:bind(?:Tooltip|Popup)|set(?:Tooltip|Popup)?Content)\((.{0,6})/g)]);

		expect(calls.length).toBeGreaterThan(5);
		expect(calls.filter((call) => call[1] !== 'label(').map((call) => call[0])).toEqual([]);
	});
});
