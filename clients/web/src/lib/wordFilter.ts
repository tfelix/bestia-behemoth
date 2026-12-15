/**
 * Masks bad words in what other players wrote. A port of the server's `net.bestia.text.WordFilter` over the same
 * lists, built in from `libs/shared`; `wordfilter-vectors.json` holds the two to the same answers.
 */

/** A letter of the folded text and the index of the char it came from; `real` is false for a leetspeak digit. */
type Letter = { char: string; at: number; real: boolean };

/** A letter and how often it follows itself: in a text the count it has, in an entry the least it needs. */
type Run = { char: string; count: number };

type Token = { letters: Letter[]; runs: Run[]; isWord: boolean };

export type WordLists = { contains: string; words: string; allow: string; reserved: string };

const SPELLED_OUT: Record<string, string> = { ä: 'ae', ö: 'oe', ü: 'ue', ß: 'ss' };

const LEET: Record<string, string> = { '0': 'o', '1': 'i', '3': 'e', '4': 'a', '5': 's', '7': 't', '@': 'a', $: 's' };

const LETTER = /^\p{L}$/u;
const MARKS = /\p{Mn}/gu;

export class WordFilter {
	private readonly contains: Run[][];
	private readonly words: Run[][];
	private readonly allow: Run[][];
	private readonly reserved: Run[][];

	constructor(lists: WordLists) {
		this.contains = entriesOf(lists.contains);
		this.words = entriesOf(lists.words);
		this.allow = entriesOf(lists.allow);
		this.reserved = entriesOf(lists.reserved);
	}

	/** False when a word of [name], or all of it read without its spaces ("F u c k"), is bad or reserved. */
	allowsName(name: string): boolean {
		const tokens = tokensOf(name);
		if (tokens.some((token) => token.isWord && this.isBad(token.runs, true))) return false;

		return !this.isBad(runsOf(tokens.flatMap((token) => token.letters)), true);
	}

	/** [text] with every bad word replaced by as many `*`, so the line keeps its length. */
	mask(text: string): string {
		const chars = text.split('');
		for (const token of tokensOf(text)) {
			if (!token.isWord || !this.isBad(token.runs, false)) continue;
			chars.fill('*', token.letters[0].at, token.letters[token.letters.length - 1].at + 1);
		}

		return chars.join('');
	}

	private isBad(runs: Run[], forName: boolean): boolean {
		if (this.words.some((entry) => isWhole(runs, entry))) return true;
		if (forName && this.reserved.some((entry) => isWhole(runs, entry))) return true;

		return this.contains.some((entry) =>
			occurrencesOf(runs, entry).some((at) => !this.isAllowedAt(runs, at, entry.length))
		);
	}

	private isAllowedAt(runs: Run[], at: number, length: number): boolean {
		return this.allow.some((entry) =>
			occurrencesOf(runs, entry).some((start) => start <= at && start + entry.length >= at + length)
		);
	}
}

function entriesOf(list: string): Run[][] {
	return list
		.split('\n')
		.map((line) => line.trim())
		.filter((line) => line.length > 0 && !line.startsWith('#'))
		.map((line) => runsOf(tokensOf(line).flatMap((token) => token.letters)))
		.filter((runs) => runs.length > 0);
}

function tokensOf(text: string): Token[] {
	const tokens: Token[] = [];
	let current: Letter[] = [];
	const close = () => {
		if (current.length === 0) return;
		tokens.push({ letters: current, runs: runsOf(current), isWord: current.some((letter) => letter.real) });
		current = [];
	};

	// By UTF-16 unit, as the server's Kotlin and the game's C# walk a string, so a mask covers the same chars.
	for (let at = 0; at < text.length; at++) {
		const folded = fold(text[at], at);
		if (folded) current.push(...folded);
		else close();
	}
	close();

	return tokens;
}

/** The letters [char] reads as, none for a combining accent, or null when it separates two words. */
function fold(char: string, at: number): Letter[] | null {
	// A lone half of an emoji cannot be normalized, and an emoji is no letter anyway.
	const code = char.charCodeAt(0);
	if (code >= 0xd800 && code <= 0xdfff) return null;

	// A dotted capital I lowers to two chars here, where Kotlin and C# give one; its dot is a mark and drops out.
	const letters: Letter[] = [];
	for (const lower of char.toLowerCase()) {
		const spelled = SPELLED_OUT[lower] ?? lower.normalize('NFD').replace(MARKS, '');
		for (const c of spelled) {
			const read = LEET[c] ?? c;
			if (!LETTER.test(read)) return null;
			letters.push({ char: read, at, real: LETTER.test(c) });
		}
	}

	return letters;
}

function runsOf(letters: Letter[]): Run[] {
	const runs: Run[] = [];
	for (const letter of letters) {
		const last = runs[runs.length - 1];
		if (last?.char === letter.char) last.count++;
		else runs.push({ char: letter.char, count: 1 });
	}

	return runs;
}

function isWhole(runs: Run[], entry: Run[]): boolean {
	return runs.length === entry.length && fitsAt(runs, 0, entry);
}

function occurrencesOf(runs: Run[], entry: Run[]): number[] {
	const found: number[] = [];
	for (let at = 0; at <= runs.length - entry.length; at++) {
		if (fitsAt(runs, at, entry)) found.push(at);
	}

	return found;
}

function fitsAt(runs: Run[], at: number, entry: Run[]): boolean {
	return entry.every((run, i) => runs[at + i].char === run.char && runs[at + i].count >= run.count);
}
