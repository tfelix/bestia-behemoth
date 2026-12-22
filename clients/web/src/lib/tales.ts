/** What is told of a world: the facts the zone counted, worded as people in the world would pass them on. */
import { skillOf } from '#lib/art.ts';
import type { Fact, GameDay } from '#lib/api/model.ts';
import { itemName, speciesName } from '#lib/names.ts';

/** Who a fact is told of when the master or guild is gone. */
export const FORGOTTEN = 'a forgotten hero';

type Wording = {
	/** As a heading over a list of numbers. */
	label: string;
	/** What was done, in the past tense, so it follows a name as well as "you". */
	did: (fact: Fact) => string;
	/** Added when it is told of the one who did the most. */
	most?: string;
};

const plural = (count: number, one: string, many = `${one}s`) => `${count.toLocaleString('en')} ${count === 1 ? one : many}`;
const n = (fact: Fact) => fact.amount ?? 0;
const species = (fact: Fact) => speciesName(fact.subject ?? '');
const item = (fact: Fact) => itemName(fact.subject ?? '');
const words = (name: string) => name.toLowerCase().replace(/_/g, ' ');
const capital = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);
const an = (noun: string) => `${/^[aeiou]/i.test(noun) ? 'an' : 'a'} ${noun}`;
const kilometres = (metres: number) => (metres < 1000 ? plural(metres, 'metre') : plural(Math.round(metres / 1000), 'kilometre'));
const skill = (fact: Fact) => skillOf(Number(fact.subject))?.name ?? 'a lost art';

/** An area in square metres, in the unit a traveller would use. */
function area(squareMetres: number): string {
	const squareKilometres = squareMetres / 1_000_000;
	return squareKilometres < 10 ? `${squareKilometres.toFixed(1)} square kilometres` : plural(Math.round(squareKilometres), 'square kilometre');
}

function killer(fact: Fact): string {
	if (fact.subject === 'PLAYER') return 'other heroes';
	if (fact.subject === 'WORLD') return 'the world itself, its depths and its cold';
	return `the ${species(fact)}`;
}

const RECORDS: Record<string, Wording> = {
	MOST_KILLS: { label: 'Bestias slain', did: (f) => `slew ${plural(n(f), 'wild Bestia')}`, most: 'more than anybody else' },
	MOST_KILLS_OF_SPECIES: {
		label: 'Of one species slain',
		did: (f) => `hunted the ${species(f)} ${plural(n(f), 'time')}`,
		most: 'and nobody pursued one kind so stubbornly'
	},
	MOST_DEATHS: { label: 'Deaths', did: (f) => `fell ${plural(n(f), 'time')} and rose again each time`, most: 'more often than anybody else' },
	NEMESIS: { label: 'Slain by one foe', did: (f) => `met a nemesis: ${killer(f)}, ${plural(n(f), 'time')} the end of the road` },
	MOST_PLAYER_KILLS: { label: 'Duels won', did: (f) => `brought down ${plural(n(f), 'other hero', 'other heroes')} in combat`, most: 'more than anybody else' },
	MOST_OUTLAWS_KILLED: { label: 'Outlaws brought down', did: (f) => `brought ${plural(n(f), 'outlaw')} to justice`, most: 'more than anybody else' },
	HIGHEST_LEVEL: { label: 'Highest level', did: (f) => `rose to level ${n(f)}`, most: 'higher than anybody else' },
	FURTHEST_WALKED: { label: 'Distance walked', did: (f) => `walked ${kilometres(n(f))}`, most: 'and nobody wore out more boots' },
	MOST_GROUND_CHARTED: {
		label: 'Ground charted',
		did: (f) => `drew ${area(n(f))} of unknown land onto the map`,
		most: 'more than anybody else'
	},
	MOST_FACTS_LEARNED: {
		label: 'History learned',
		did: (f) => `learned ${plural(n(f), 'secret')} of the old days`,
		most: 'and is called the greatest scholar of the age'
	},
	MOST_CACHES_DUG: { label: 'Treasures dug up', did: (f) => `dug up ${plural(n(f), 'buried treasure')}`, most: 'more than anybody else' },
	MOST_BUILDINGS: { label: 'Buildings raised', did: (f) => `raised ${plural(n(f), 'building')}`, most: 'more than anybody else' },
	MOST_TOWNS_HELPED: { label: 'Towns helped to grow', did: (f) => `gave gold to help ${plural(n(f), 'town')} grow`, most: 'more than anybody else' },
	MOST_SPECIES_CAUGHT: {
		label: 'Different species caught',
		did: (f) => `caught Bestias of ${plural(n(f), 'different kind')}`,
		most: 'more than anybody else'
	},
	GREATEST_LOSS: { label: 'Greatest loss', did: (f) => `lost ${an(species(f))} of level ${n(f)}, and it never came back` },
	RAREST_DROP: {
		label: 'Rarest find',
		did: (f) => `took ${an(item(f))} from a fallen Bestia, which happens once in ${n(f).toLocaleString('en')} times`,
		most: 'the luckiest find of the age'
	},
	HIGHEST_UPGRADE: { label: 'Highest upgrade', did: (f) => `forged ${an(item(f))} up to +${n(f)}`, most: 'finer than anybody else' },
	MOST_CRAFTED: { label: 'Works crafted', did: (f) => `finished ${plural(n(f), 'work')} with their own hands`, most: 'more than anybody else' },
	MOST_FAMOUS_CRAFTER: {
		label: 'Most famous crafter',
		did: (f) => `made works that ${plural(n(f), 'other hero', 'other heroes')} carried`,
		most: 'and no maker was better known'
	},
	MOST_PARCELS: { label: 'Parcels delivered', did: (f) => `brought ${plural(n(f), 'parcel')} to their door`, most: 'more than anybody else' },
	MOST_CARD_WINS: { label: 'Card matches won', did: (f) => `won ${plural(n(f), 'game')} of cards`, most: 'more than anybody else' },
	MOST_RIFTS_SEALED: { label: 'Rifts sealed', did: (f) => `sealed ${plural(n(f), 'rift')}`, most: 'more than anybody else' },
	MOST_RIFTS_KINDLED: { label: 'Rifts kindled', did: (f) => `kindled ${plural(n(f), 'rift')}`, most: 'more than anybody else' },
	MOST_HONOR: { label: 'Highest honour', did: (f) => `earned an honour of ${n(f)}`, most: 'and no name was spoken with more respect' },
	MOST_INFAMY: { label: 'Deepest disgrace', did: (f) => `sank to an honour of -${n(f)}`, most: 'and mothers warned their children of that name' },
	MOST_THEFTS: { label: 'Thefts', did: (f) => `took ${plural(n(f), 'thing')} that belonged to others`, most: 'more than anybody else' },
	HIGHEST_GUILD_LEVEL: { label: 'Highest guild level', did: (f) => `grew to guild level ${n(f)}`, most: 'mightier than any other guild' },
	MOST_STRONGHOLDS_TAKEN: {
		label: 'Strongholds taken',
		did: (f) => `stormed ${plural(n(f), 'Stronghold')}`,
		most: 'more than any other guild'
	}
};

/** Each follows "was the first to". One that is not the first of its kind stands in LATER as well. */
const FIRSTS: Record<string, Wording> = {
	WORLD_BOSS_CAUGHT: { label: 'World boss caught', did: (f) => `catch the ${species(f)}` },
	SPECIES_SLAIN: { label: 'First of a species slain', did: (f) => `defeat ${an(species(f))}` },
	LEVEL_REACHED: { label: 'Level reached first', did: (f) => `reach level ${f.subject}` },
	PROFESSION_LEVEL_REACHED: { label: 'Level reached first in a profession', did: (f) => professionLevel(f) },
	SKILL_MASTERED: { label: 'Skill mastered first', did: (f) => `master ${skill(f)}` },
	PROVINCE_ENTERED: { label: 'Province entered first', did: (f) => `set foot in ${f.name}` },
	PROVINCE_CHARTED: { label: 'Province charted first', did: (f) => `chart all of ${f.name}` },
	RUIN_FOUND: { label: 'Ruin found', did: (f) => `stand among the ruins${f.name ? ` of ${f.name}` : ''}` },
	GRAVE_FOUND: { label: 'Grave found', did: (f) => `find the grave of ${f.name ?? 'an old hero'}` },
	BATTLEFIELD_FOUND: { label: 'Battlefield found', did: (f) => `walk the old battlefield${f.name ? ` of ${f.name}` : ''}` },
	CACHE_DUG: { label: 'First treasure', did: () => 'dig up a buried treasure' },
	SPLENDID_CACHE_DUG: { label: 'First splendid treasure', did: () => 'dig up a truly splendid treasure' },
	RELIC_FOUND: { label: 'Lost relic found', did: (f) => `hold ${f.name ?? 'a lost relic'} again after all those ages` },
	EMPYRITE_SEED_FOUND: { label: 'Empyrite seed found', did: (f) => `discover the Empyrite seed${f.name ? ` ${f.name}` : ''}` },
	BUILDING_RAISED: { label: 'First building of its kind', did: (f) => `raise ${an(words(f.subject ?? 'building'))}` },
	TOWN_FOUNDED: { label: 'Town founded', did: (f) => `found a town of their own, ${f.name}` },
	GUILD_FOUNDED: { label: 'Guild founded', did: () => 'gather under a banner of its own' },
	STRONGHOLD_HELD: { label: 'Stronghold held', did: (f) => `hold a Stronghold${f.name ? `, ${f.name}` : ''}` },
	SPECIES_CAUGHT: { label: 'First of a species caught', did: (f) => `catch ${an(species(f))}` },
	BESTIA_BRED: { label: 'First Bestia bred', did: (f) => `see a Bestia of their own breeding hatch, ${an(species(f))}` },
	PERFECT_BESTIA: { label: 'First perfect Bestia', did: (f) => `raise a flawless Bestia, ${an(species(f))}` },
	RECIPE_DISCOVERED: { label: 'Recipe discovered first', did: (f) => `find out how to make ${an(item(f))}` },
	STRONGBOX_FISHED: { label: 'Sunken strongbox fished up', did: () => 'pull a sunken strongbox out of the water' }
};

/** What every town, guild and Stronghold after the first one did, in the past tense. */
const LATER: Partial<Record<string, (fact: Fact) => string>> = {
	TOWN_FOUNDED: (f) => `founded a town of their own, ${f.name}`,
	GUILD_FOUNDED: () => 'gathered under a banner of its own',
	STRONGHOLD_HELD: (f) => `held a Stronghold${f.name ? `, ${f.name}` : ''}`
};

function firstOrLater(fact: Fact, was: string): string {
	const later = LATER[fact.kind];
	return later && fact.place > 1 ? later(fact) : `${was} the first to ${FIRSTS[fact.kind].did(fact)}`;
}

function professionLevel(fact: Fact): string {
	const [profession, level] = (fact.subject ?? '').split('/');
	return `reach level ${level} as ${an(words(profession))}`;
}

/** The few that are neither a record nor a first; each is a whole sentence with its own holders in it. */
const TALES: Record<string, { label: string; told: (fact: Fact, who: string) => string }> = {
	WORLD_BOSS_SLAIN: { label: 'World boss beaten', told: (f, who) => `the ${species(f)} was beaten at last, by the hands of ${who}` },
	TOWN_GREW: {
		label: 'Town grown',
		told: (f, who) => `${f.name} became the first ${f.subject === 'CITY_LEVEL' ? 'city' : 'town'} built by heroes, thanks to ${who}`
	},
	TEMPLE_BUILT: { label: 'Temple built', told: (f) => `the Order of ${capital(words(f.subject ?? ''))} raised the first temple of its own` },
	CITADEL_BUILT: { label: 'Citadel built', told: (f) => `the Order of ${capital(words(f.subject ?? ''))} raised the first citadel` },
	GOD_REMEMBERED: { label: 'God remembered', told: (f, who) => `${f.name ?? 'a forgotten god'} is prayed to again because ${who} remembered` },
	HOUSE_CLAIMED: { label: 'House claimed', told: (f, who) => `the old House ${f.name ?? ''} lives on, for ${who} took up its name` },
	OLDEST_TOWN: { label: 'Oldest town standing', told: (f, who) => `${f.name}, founded by ${who}, outlasted every other town of heroes` },
	LONGEST_HELD_STRONGHOLD: {
		label: 'Stronghold held longest',
		told: (f, who) => `${who} held ${f.name ?? 'its Stronghold'} for ${plural(n(f), 'day')}, longer than any other`
	},
	RAREST_PROFESSION: { label: 'Rarest profession', told: (f, who) => `few ever lived as ${an(words(f.subject ?? ''))}; ${who} did` },
	COMMONEST_PROFESSION: {
		label: 'Commonest profession',
		told: (f) => `you could not throw a stone without hitting ${an(words(f.subject ?? ''))}: there were ${n(f).toLocaleString('en')} of them`
	},
	RAREST_SKILL: { label: 'Rarest skill', told: (f, who) => `hardly anybody knew ${skill(f)}, but ${who} did` },
	COMMONEST_SKILL: { label: 'Commonest skill', told: (f) => `${skill(f)} was no secret: ${plural(n(f), 'hero', 'heroes')} knew it` },
	THERE_ON_THE_LAST_DAY: { label: 'There on the last day', told: (_, who) => `on the very last day, ${who} stood under the sky and watched` }
};

const OPENINGS = [
	'They say that',
	'It is told around the fires that',
	'The bards still sing that',
	'Old sailors swear that',
	'Grandmothers tell their grandchildren that',
	'In every tavern you will hear that',
	'The chronicles keep the memory that',
	'Travellers whisper that'
];

/** What a kind of fact is called in a list, for a GM. */
export function factLabel(kind: string): string {
	return (RECORDS[kind] ?? FIRSTS[kind] ?? TALES[kind])?.label ?? capital(words(kind));
}

/** "Ayla", "Ayla and Bran", "Ayla, Bran and 12 others". */
export function holders(fact: Fact, most = 4): string {
	const known = fact.holders.filter((name) => name !== '');
	if (known.length === 0) return FORGOTTEN;

	const others = fact.holders.length - Math.min(known.length, most);
	const named = known.slice(0, most);
	if (others > 0) return `${named.join(', ')} and ${plural(others, 'other')}`;
	return named.length === 1 ? named[0] : `${named.slice(0, -1).join(', ')} and ${named.at(-1)}`;
}

function ordinal(value: number): string {
	const tens = value % 100;
	const suffix = tens >= 11 && tens <= 13 ? 'th' : (['th', 'st', 'nd', 'rd'][value % 10] ?? 'th');
	return `${value}${suffix}`;
}

/** Always the world's own calendar: when it was for the player at home is nobody's business. */
export function onDay(day: GameDay): string {
	return `on the ${ordinal(day.day)} day of the ${ordinal(day.month)} month of the ${ordinal(day.year)} year`;
}

const OF_GUILD = new Set(['GUILD_FOUNDED', 'STRONGHOLD_HELD', 'LONGEST_HELD_STRONGHOLD', 'HIGHEST_GUILD_LEVEL', 'MOST_STRONGHOLDS_TAKEN']);
const NO_SINGLE_DAY = new Set(['THERE_ON_THE_LAST_DAY', 'OLDEST_TOWN', 'LONGEST_HELD_STRONGHOLD']);

/** When it happened, or null where one day would make no sense. */
export function whenOf(fact: Fact): string | null {
	return fact.day && !NO_SINGLE_DAY.has(fact.kind) ? onDay(fact.day) : null;
}

/** What happened, without an opening: "Ayla slew 312 wild Bestias, more than anybody else". Null for a kind this app does not know. */
export function deed(fact: Fact): string | null {
	const who = OF_GUILD.has(fact.kind) ? `the guild ${holders(fact)}` : holders(fact);
	const record = RECORDS[fact.kind];
	if (record) return `${who} ${record.did(fact)}${record.most && fact.place === 1 ? `, ${record.most}` : ''}`;

	if (FIRSTS[fact.kind]) return `${who} ${firstOrLater(fact, 'was')}`;

	return TALES[fact.kind]?.told(fact, who) ?? null;
}

/** A sentence of the world's tale. [turn] varies how it opens. */
export function tale(fact: Fact, turn: number): string | null {
	const told = deed(fact);
	if (told === null) return null;

	const when = whenOf(fact) ? `, ${whenOf(fact)}` : '';
	return `${OPENINGS[turn % OPENINGS.length]} ${told}${when}.`;
}

/** The same told to the one who did it: "You slew 312 wild Bestias." */
export function ownTale(fact: Fact): string | null {
	const asYou = (text: string) => text.replace(/\btheir own\b/g, 'your own');
	const when = whenOf(fact) ? `, ${whenOf(fact)}` : '';
	const record = RECORDS[fact.kind];
	if (record) return `You ${asYou(record.did(fact))}.`;

	if (FIRSTS[fact.kind]) return `You ${asYou(firstOrLater(fact, 'were'))}${when}.`;

	const told = TALES[fact.kind]?.told({ ...fact, holders: ['you'] }, 'you');
	return told ? `${capital(told)}${when}.` : null;
}

/** [most] facts at random, one of each kind at most, so every reading tells something else. */
export function pick(facts: Fact[], most: number, random: () => number = Math.random): Fact[] {
	const shuffled = facts.map((fact) => ({ fact, order: random() })).sort((a, b) => a.order - b.order);
	const seen = new Set<string>();
	return shuffled
		.map(({ fact }) => fact)
		.filter((fact) => deed(fact) !== null && !seen.has(fact.kind) && seen.add(fact.kind))
		.slice(0, most);
}
