declare module 'virtual:bestia-names' {
	/** English text by translation key, from the game client's items.csv, bestias.csv and parts of general.csv. */
	const names: Record<string, string>;
	export default names;
}

declare module 'virtual:bestia-word-lists' {
	/** The server's word lists from libs/shared, each file's text as it is. */
	const lists: import('#lib/wordFilter.ts').WordLists;
	export default lists;
}
