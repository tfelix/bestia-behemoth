declare module 'virtual:bestia-names' {
	/** English names by translation key, from the game client's items.csv and bestias.csv, and parts of general.csv. */
	const names: Record<string, string>;
	export default names;
}

declare module 'virtual:bestia-descriptions' {
	/** English text by translation key, for the `_DESC` keys of items.csv and bestias.csv. */
	const descriptions: Record<string, string>;
	export default descriptions;
}

declare module 'virtual:bestia-art' {
	/** Picture URLs by the server's identifiers, from the game client's resources; see gameArt.ts. */
	export const items: Record<string, string>;
	export const portraits: Record<string, string>;
	export const skills: Record<number, import('../gameArt.ts').Skill>;
}

declare module 'virtual:bestia-word-lists' {
	/** The server's word lists from libs/shared, each file's text as it is. */
	const lists: import('#lib/wordFilter.ts').WordLists;
	export default lists;
}
