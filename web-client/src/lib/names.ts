import names from 'virtual:bestia-names';

/** An item's name as the game shows it, from its identifier (`gold_coin` is `GOLD_COIN` in items.csv). */
export function itemName(identifier: string): string {
	return names[identifier.toUpperCase()] ?? identifier;
}

export function itemDescription(identifier: string): string | null {
	return names[`${identifier.toUpperCase()}_DESC`] ?? null;
}

/** A species' name, from bestias.csv's `BESTIA_<IDENTIFIER>`. */
export function speciesName(identifier: string): string {
	return names[`BESTIA_${identifier.toUpperCase()}`] ?? identifier;
}

export function speciesDescription(identifier: string): string | null {
	return names[`BESTIA_${identifier.toUpperCase()}_DESC`] ?? null;
}

/** A biome's name, from general.csv's `BIOME_<NAME>`. */
export function biomeName(biome: string): string {
	return names[`BIOME_${biome}`] ?? biome.toLowerCase().replace(/_/g, ' ');
}

/** A weather kind's name, from general.csv's `WEATHER_KIND_<KIND>`: "heavy rain", "mana storm". */
export function weatherName(kind: string): string {
	return names[`WEATHER_KIND_${kind}`] ?? kind.toLowerCase().replace(/_/g, ' ');
}

/** What a job means to a player, in the words of the game's Bestia orders. */
export const JOB_TEXT: Record<string, { name: string; text: string }> = {
	GUARD: { name: 'Guard', text: 'Roams around where it was left and drives off anything hostile that comes near.' },
	GATHER: {
		name: 'Gather',
		text: 'Collects sticks, plants, crystals and logs around where it was left and carries them to your nearest chest.'
	},
	CRAFT: {
		name: 'Craft',
		text: 'Works your stations around where it was left that take any free crafter, and carries what it makes to the chest next to them.'
	},
	TEND: {
		name: 'Tend',
		text: 'Looks after your Mana Harvesters around where it was left: takes the crystals out and carries them to your nearest chest, and loads the harvesters with mana dust from that chest.'
	},
	MINE: {
		name: 'Mine',
		text: 'Digs the ore below your mining shafts around where it was left and carries it to your nearest chest.'
	},
	BUILD: {
		name: 'Build',
		text: 'Builds your construction sites around where it was left, then repairs your buildings there where repairs are allowed.'
	},
	COURIER: {
		name: 'Courier',
		text: 'Runs the mail from the post office around where it was left: takes sealed sacks it can carry and the road allows, and brings them to their office. The pay goes into its bag.'
	},
	TRANSPORT: {
		name: 'Transport',
		text: 'Carries goods along its route from one of your chests to another, and brings food back.'
	},
	FOLLOW: {
		name: 'Follow',
		text: 'Stays close to you while you play and helps in your fights. When you log out, it goes to its work area.'
	},
	REST: { name: 'Rest', text: 'Stays around where it was left, eats and sleeps as needed.' }
};

export const COURAGE_NAME: Record<string, string> = {
	TIMID: 'Timid',
	CAREFUL: 'Careful',
	STEADY: 'Steady',
	BOLD: 'Bold',
	BRAVE: 'Brave'
};
