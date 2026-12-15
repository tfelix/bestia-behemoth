import { describe, expect, it } from 'vitest';
import { banHours, kindLabel, refusal, statusLabel } from './gm';

describe('gm', () => {
	it('bans for good when the duration is left empty', () => {
		expect(banHours('')).toBeNull();
		expect(banHours('  ')).toBeNull();
	});

	it('reads whole hours and refuses anything else', () => {
		expect(banHours('24')).toBe(24);
		expect(banHours('0')).toBeUndefined();
		expect(banHours('1.5')).toBeUndefined();
		expect(banHours('soon')).toBeUndefined();
		expect(banHours('999999')).toBeUndefined();
	});

	it('words the refusals of the login server', () => {
		expect(refusal(403)).toContain('may not');
		expect(refusal(404)).toContain('no such account');
		expect(refusal(504)).toContain('may or may not');
	});

	it('words the kinds and states of a report, and keeps unknown ones readable', () => {
		expect(kindLabel('CRASH')).toBe('Crash');
		expect(statusLabel('SENT')).toBe('published');
		expect(statusLabel('NEW_STATE')).toBe('new_state');
	});
});
