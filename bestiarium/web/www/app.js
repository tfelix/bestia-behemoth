// The page only draws the view it gets from the engine and turns clicks into actions.
// It keeps no rules of its own: what is clickable comes from `view.options`.

const engine = await loadEngine();
// `texts` holds the rules text of each card by id, worded by the engine.
const { hash: rulesHash, rules, texts } = engine({ op: "rules" });
const cards = new Map(rules.cards.map((card) => [card.id, card]));

const HUMAN = "first";
const DEMO_ELEMENTS = ["fire", "water", "earth", "wind", "holy", "shadow"];
const PHASES = [
  ["dawn", "Dawn"],
  ["first_main", "First Main"],
  ["attack", "Attack"],
  ["guard", "Guard"],
  ["second_main", "Second Main"],
  ["dusk", "Dusk"],
];
const AUTO_STEP_MS = 450;
const LOW_TIME_MS = 20_000;

let view = null;
let viewShownAt = 0;
// What the master is in the middle of choosing: a target, attackers, or guards.
let choice = newChoice();

const $ = (id) => document.getElementById(id);

async function loadEngine() {
  const { instance } = await WebAssembly.instantiateStreaming(fetch("bestiarium_web.wasm"), {});
  const { memory, alloc, dealloc, call } = instance.exports;
  return (request) => {
    const input = new TextEncoder().encode(JSON.stringify(request));
    const inputAt = alloc(input.length);
    new Uint8Array(memory.buffer, inputAt, input.length).set(input);
    const packed = call(inputAt, input.length);
    dealloc(inputAt, input.length);
    const outputAt = Number(packed >> 32n);
    const outputLength = Number(packed & 0xffffffffn);
    const output = new TextDecoder().decode(new Uint8Array(memory.buffer, outputAt, outputLength));
    dealloc(outputAt, outputLength);
    return JSON.parse(output);
  };
}

function newChoice() {
  const inPacks = Object.entries(view?.state.battle.packs ?? {}).flat().map(Number);
  return {
    invoke: null,
    xFor: null,
    abilitiesOf: null,
    // A pack is formed before the attack, so its two members are attackers already.
    attackers: new Set(inPacks),
    guards: new Map(),
    pickedGuard: null,
    // Cards of a foreseen deck top that already have their place, as numbers below the top.
    onTop: [],
    underDeck: [],
  };
}

// ---- talking to the engine ----

function newGame() {
  const seed = Array.from(crypto.getRandomValues(new Uint8Array(16)), (b) => b.toString(16).padStart(2, "0")).join("");
  $("log").replaceChildren();
  show(engine({ op: "new_game", seed, decks: [$("deck-human").value, $("deck-bot").value], now: Date.now() }));
}

function act(action) {
  const answer = engine({ op: "act", action, now: Date.now() });
  if (answer.error) {
    $("prompt-text").textContent = `Not allowed: ${answer.error}`;
    return;
  }
  show(answer);
}

function show(newView) {
  view = newView;
  viewShownAt = Date.now();
  choice = newChoice();
  appendLog(view.events);
  render();
  const idle = idleAction();
  if (idle && $("auto-pass").checked) {
    setTimeout(() => view === newView && act(idle), AUTO_STEP_MS);
  }
}

/** The action to take without asking, when the master has no real choice. */
function idleAction() {
  if (view.result) return null;
  const awaiting = awaitingHuman();
  if (awaiting === "initiative" && view.options.only_pass) return "pass";
  if (awaiting === "attackers" && view.options.attackers.length === 0) return { attack: { attackers: [] } };
  if (awaiting === "guards" && view.options.guards.length === 0) return { guard: { guards: [] } };
  return null;
}

/** What the game waits for from the human, like "initiative", "guards" or "upkeep", else null. */
function awaitingHuman() {
  if (view.result) return null;
  const [kind, seat] = Object.entries(view.state.awaiting)[0];
  return seat === HUMAN ? kind : null;
}

// ---- clicks ----

function clickHandCard({ position, card }) {
  const awaiting = awaitingHuman();
  if (awaiting === "discard") return act({ discard: { position, card } });
  if (awaiting !== "initiative") return;
  if (view.options.wellsprings.includes(position)) return act({ play_wellspring: { position, card } });
  const option = view.options.invokes.find((invoke) => invoke.position === position);
  if (!option) return;
  if (cards.get(card).x) {
    choice.xFor = option;
    return render();
  }
  startInvoke(option, 0);
}

/** Invokes at once if the card has no target, else asks for one. */
function startInvoke(option, x) {
  const { position, card } = option;
  const send = (target) => ({ invoke: { position, card, target, x } });
  choice.xFor = null;
  if (option.targets.length === 1 && option.targets[0] === null) return act(send(null));
  choice.invoke = { ...option, send };
  render();
}

/** One more card of the deck top gets its place. With the last one the order goes to the engine. */
function arrangeNext(offset, pile) {
  pile.push(offset);
  const { onTop, underDeck } = choice;
  if (onTop.length + underDeck.length === view.arrange.length) return act({ arrange: { top: onTop, bottom: underDeck } });
  render();
}

function clickTarget(target) {
  act(choice.invoke.send(target));
}

/** Uses an ability at once if it has no target, else asks for one like for an invoked card. */
function useAbility(option) {
  const { source, ability } = option;
  const send = (target) => ({ activate: { source, ability, target } });
  if (option.targets.length === 1 && option.targets[0] === null) return act(send(null));
  choice.abilitiesOf = null;
  choice.invoke = { ...option, send };
  render();
}

const abilitiesOf = (id) => view.options.activations.filter((option) => option.source === id);

function clickFieldCard(id, onField) {
  if (choice.invoke) {
    const target = fieldTarget(id);
    if (target) clickTarget(target);
    return;
  }
  const awaiting = awaitingHuman();
  const own = onField.master === HUMAN;
  if (awaiting === "initiative" && own && view.options.channels.includes(id)) {
    return act({ channel: { source: id } });
  }
  if (awaiting === "initiative" && abilitiesOf(id).length) choice.abilitiesOf = id;
  if (awaiting === "attackers" && view.options.attackers.includes(id)) {
    choice.attackers.has(id) ? choice.attackers.delete(id) : choice.attackers.add(id);
  }
  if (awaiting === "guards") {
    if (own && canGuardAnything(id)) {
      choice.guards.delete(id);
      choice.pickedGuard = choice.pickedGuard === id ? null : id;
    } else if (!own && choice.pickedGuard !== null && canGuard(choice.pickedGuard, id)) {
      choice.guards.set(choice.pickedGuard, id);
      choice.pickedGuard = null;
    }
  }
  render();
}

const sameTarget = (a, b) => JSON.stringify(a) === JSON.stringify(b);
/** A card on the field is aimed at as a Bestia or as a fixture (Relic or Sigil), by its kind. */
const fieldTarget = (id) => [{ bestia: id }, { fixture: id }].find(isTarget);
const isTarget = (target) => choice.invoke?.targets.some((legal) => sameTarget(legal, target)) ?? false;
const canGuard = (guard, attacker) =>
  view.options.guards.some((order) => order.guard === guard && order.attacker === attacker);
const canGuardAnything = (guard) => view.options.guards.some((order) => order.guard === guard);

// ---- drawing ----

function render() {
  const { state } = view;
  renderMaster($("master-bot"), "second", "Opponent");
  renderMaster($("master-human"), HUMAN, "You");
  renderPhases();
  renderField();
  $("chain").replaceChildren(...state.chain.map(spellElement));
  $("hand").replaceChildren(...view.hand.map(handElement));
  renderPrompt();
  $("log-length").textContent = `(${view.log_length} entries)`;
  renderVerdict();
}

function renderMaster(element, seat, name) {
  const master = view.state[seat];
  const target = { master: seat };
  const mana = Object.entries(master.mana).map(([el, amount]) => pip(el, amount));
  const backs = seat === HUMAN ? [] : Array.from({ length: master.hand_size }, () => el("span", "back"));
  element.replaceChildren(
    el("span", "name", name),
    el("span", "health", `♥ ${master.health}`),
    el("span", "stat", `Deck ${master.deck_size}`),
    el("span", "stat", `Hand ${master.hand_size}`),
    el("span", "stat", `Grave ${master.grave.length}`),
    clockElement(seat),
    ...mana,
    ...backs,
  );
  element.classList.toggle("can", isTarget(target));
  element.onclick = isTarget(target) ? () => clickTarget(target) : null;
}

function renderPhases() {
  const { state } = view;
  const whose = state.active === HUMAN ? "your turn" : "opponent's turn";
  const items = PHASES.map(([key, label]) => el("li", key === state.phase ? "now" : "", label));
  $("phases").replaceChildren(el("li", "turn", `Turn ${state.turn}, ${whose}`), ...items);
}

function renderField() {
  const rows = { first: { bestias: [], wellsprings: [] }, second: { bestias: [], wellsprings: [] } };
  for (const [key, onField] of Object.entries(view.state.field)) {
    const kind = cards.get(onField.card).kind === "wellspring" ? "wellsprings" : "bestias";
    rows[onField.master][kind].push(fieldElement(Number(key), onField));
  }
  $("field-bot-wellsprings").replaceChildren(...rows.second.wellsprings);
  $("field-bot-bestias").replaceChildren(...rows.second.bestias);
  $("field-human-bestias").replaceChildren(...rows.first.bestias);
  $("field-human-wellsprings").replaceChildren(...rows.first.wellsprings);
}

function fieldElement(id, onField) {
  const def = cards.get(onField.card);
  const isWellspring = def.kind === "wellspring";
  const element = cardElement(def, { small: isWellspring, onField, fieldId: id });
  const awaiting = awaitingHuman();
  const own = onField.master === HUMAN;
  const { battle } = view.state;

  let clickable = false;
  if (choice.invoke) clickable = fieldTarget(id) !== undefined;
  else if (awaiting === "initiative") {
    clickable = own && (view.options.channels.includes(id) || abilitiesOf(id).length > 0);
  }
  else if (awaiting === "attackers") clickable = view.options.attackers.includes(id);
  else if (awaiting === "guards") {
    clickable = own ? canGuardAnything(id) : choice.pickedGuard !== null && canGuard(choice.pickedGuard, id);
  }
  element.classList.toggle("can", clickable);
  element.classList.toggle("exhausted", onField.exhausted);
  element.classList.toggle("picked", choice.attackers.has(id) || choice.pickedGuard === id);
  if (clickable) element.onclick = () => clickFieldCard(id, onField);

  const guarded = choice.guards.get(id) ?? guardedAttackerOf(id);
  let tag = "";
  const packs = Object.entries(battle.packs ?? {});
  if (packs.some(([behind]) => Number(behind) === id)) tag = "pack, behind";
  else if (packs.some(([, front]) => front === id)) tag = "pack, in front";
  else if (battle.attackers.includes(id)) tag = "attacks";
  else if (guarded !== undefined) tag = `guards ${cards.get(view.state.field[guarded]?.card)?.name ?? ""}`;
  else if (onField.drowsy) tag = "drowsy";
  if (tag) element.append(el("span", "tag", tag));
  return element;
}

function guardedAttackerOf(guard) {
  const pair = Object.entries(view.state.battle.guards).find(([, guards]) => guards.includes(guard));
  return pair ? Number(pair[0]) : undefined;
}

function handElement(inHand) {
  const element = cardElement(cards.get(inHand.card), {});
  const awaiting = awaitingHuman();
  const playable =
    awaiting === "discard" ||
    (awaiting === "initiative" &&
      (view.options.wellsprings.includes(inHand.position) ||
        view.options.invokes.some((invoke) => invoke.position === inHand.position)));
  element.classList.add(playable ? "can" : "cannot");
  element.classList.toggle("picked", choice.invoke?.position === inHand.position);
  if (playable) element.onclick = () => clickHandCard(inHand);
  return element;
}

function spellElement(spell) {
  const element = cardElement(cards.get(spell.card), { small: true });
  const target = { spell: spell.id };
  const whose = spell.master === HUMAN ? "yours" : "opponent's";
  element.append(el("div", "kind", spell.ability === undefined ? whose : `ability, ${whose}`));
  element.classList.toggle("can", isTarget(target));
  if (isTarget(target)) element.onclick = () => clickTarget(target);
  return element;
}

function cardElement(def, { small = false, onField = null, fieldId = null }) {
  const element = el("div", small ? "card small" : "card");
  element.style.setProperty("--el", `var(--${elementOf(def)})`);
  const cost = el("span", "cost");
  if (def.x) cost.append(pip("normal", "X"));
  cost.append(...Object.entries(def.cost ?? {}).map(([element, amount]) => pip(element, amount)));
  const title = el("div", "title");
  title.append(el("span", "", def.name), cost);
  element.append(title, el("div", "kind", kindLabel(def)));
  if (!small) element.append(cardText(def));
  if (def.kind === "bestia") {
    const [attack, health] = fieldId === null ? [def.attack, def.health] : view.numbers[fieldId];
    const numbers = el("span", "numbers", `${attack} / ${health}`);
    numbers.classList.toggle("hurt", (onField?.damage ?? 0) > 0);
    element.append(numbers);
  }
  return element;
}

const elementOf = (def) => def.element ?? Object.keys(def.cost ?? {}).find((e) => e !== "normal") ?? "normal";
const kindLabel = (def) => def.kind[0].toUpperCase() + def.kind.slice(1);

function cardText(def) {
  return el("div", "text", texts[def.id]);
}

function renderPrompt() {
  const buttons = [];
  let text = "";
  const awaiting = awaitingHuman();
  const { chain } = view.state;
  const outcome = view.result;
  if (outcome) {
    text = outcome === "draw" ? "The match is a draw." : outcome.won === HUMAN ? "You won." : "You lost.";
  } else if (choice.xFor) {
    const { max_x: maxX, card } = choice.xFor;
    text = `Choose X for ${cards.get(card).name}. You pay it with mana of any element.`;
    const values = Array.from({ length: Math.min(maxX, 12) }, (_, index) => index + 1);
    buttons.push(...values.map((x) => button(String(x), () => startInvoke(choice.xFor, x))));
    buttons.push(button("Cancel", () => ((choice.xFor = null), render())));
  } else if (awaiting === "upkeep") {
    const { card, cost, can_pay: canPay } = view.options.upkeep;
    text = `${cards.get(card).name} asks for its upkeep: ${cost}. If you do not pay: see the card.`;
    if (canPay) buttons.push(button("Pay", () => act("pay_upkeep"), true));
    buttons.push(button("Do not pay", () => act("skip_upkeep"), !canPay));
  } else if (awaiting === "arrange") {
    text =
      "Foresee: these are the top cards of your deck. Put each on top or under the deck. " +
      "You draw the cards on top in the order you click them.";
    const { onTop, underDeck } = choice;
    const placed = [...onTop, ...underDeck];
    const left = view.arrange.map((card, offset) => ({ card, offset })).filter(({ offset }) => !placed.includes(offset));
    for (const { card, offset } of left) {
      const name = cards.get(card).name;
      buttons.push(button(`${name}: on top`, () => arrangeNext(offset, onTop), true));
      buttons.push(button(`${name}: under the deck`, () => arrangeNext(offset, underDeck)));
    }
    if (placed.length) buttons.push(button("Start over", () => ((choice.onTop = []), (choice.underDeck = []), render())));
  } else if (choice.invoke) {
    text = `Choose a target for ${cards.get(choice.invoke.card).name}.`;
    if (isTarget(null)) buttons.push(button("Without target", () => clickTarget(null)));
    buttons.push(button("Cancel", () => ((choice.invoke = null), render())));
  } else if (choice.abilitiesOf !== null) {
    text = `Use an ability of ${cards.get(view.state.field[choice.abilitiesOf].card).name}?`;
    buttons.push(...abilitiesOf(choice.abilitiesOf).map((option) => button(option.text, () => useAbility(option), true)));
    buttons.push(button("Cancel", () => ((choice.abilitiesOf = null), render())));
  } else if (awaiting === "mulligan") {
    text = "This is your start hand. Keep it, or shuffle it back and draw one card fewer.";
    buttons.push(button("Keep", () => act("keep"), true));
    if (view.options.mulligan) buttons.push(button("Mulligan", () => act("mulligan")));
  } else if (awaiting === "initiative") {
    const beforeClash = view.state.phase === "guard" ? "The guards are named. Use a Quick or an ability now, or pass and the damage is dealt." : null;
    text = chain.length ? "A spell is on the chain. Answer with a Quick, or let it happen." : (beforeClash ?? "Play cards, or pass.");
    buttons.push(button(chain.length ? "Let it happen" : "Pass", () => act("pass"), true));
  } else if (awaiting === "attackers") {
    const attackers = [...choice.attackers];
    text = "Click the Bestias that attack. Two of them can form a pack if one has Pack.";
    buttons.push(
      button(attackers.length ? `Attack with ${attackers.length}` : "No attack", () => act({ attack: { attackers } }), true),
    );
    const nameOf = (id) => cards.get(view.state.field[id].card).name;
    const packs = view.options.packs.filter((pair) => pair.every((id) => choice.attackers.has(id)));
    buttons.push(
      ...packs.map(([front, behind]) =>
        button(`Pack: ${nameOf(front)} in front of ${nameOf(behind)}`, () => act({ form_pack: { front, behind } })),
      ),
    );
  } else if (awaiting === "guards") {
    const guards = [...choice.guards].map(([guard, attacker]) => ({ guard, attacker }));
    text = choice.pickedGuard === null ? "Click a Bestia of yours to guard with." : "Now click the attacker it guards against.";
    const needy = Object.entries(view.options.guards_needed);
    text += needy.map(([id, needed]) => ` ${cards.get(view.state.field[id].card).name} needs ${needed} guards.`).join("");
    buttons.push(button(guards.length ? `Guard with ${guards.length}` : "No guard", () => act({ guard: { guards } }), true));
  } else if (awaiting === "discard") {
    text = "You hold more than 7 cards. Click one to discard.";
  } else {
    text = "The opponent is thinking.";
  }
  if (!outcome) buttons.push(button("Concede", () => act("concede")));
  $("prompt-text").textContent = text;
  $("prompt-buttons").replaceChildren(...buttons);
}

function appendLog(events) {
  const items = events.map(({ seat, text, hash }) => {
    const item = el("li");
    const who = el("span", seat === HUMAN ? "who" : "who bot", seat === HUMAN ? "You" : "Opp.");
    item.append(who, el("span", "what", text), el("span", "hash", hash.slice(0, 8)));
    item.title = `Entry hash ${hash}`;
    return item;
  });
  $("log").append(...items);
  $("log").lastElementChild?.scrollIntoView({ block: "nearest" });
}

function clockElement(seat) {
  const clock = el("span", view.clock.running === seat ? "clock running" : "clock");
  clock.dataset.seat = seat;
  clock.title = "Time left. It runs while the match waits for this master.";
  drawClock(clock);
  return clock;
}

function drawClock(clock) {
  const left = timeLeftMs(clock.dataset.seat);
  const seconds = Math.ceil(left / 1000);
  clock.textContent = `⏱ ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
  clock.classList.toggle("low", left < LOW_TIME_MS);
}

/** The module only knows the time of the last request, so the page counts down from there. */
function timeLeftMs(seat) {
  const sinceView = view.clock.running === seat ? Date.now() - viewShownAt : 0;
  return Math.max(0, view.clock[seat] - sinceView);
}

function tickClocks() {
  if (!view?.clock.running) return;
  document.querySelectorAll(".clock").forEach(drawClock);
  // The referee decides when the time is up, not the page.
  if (timeLeftMs(view.clock.running) === 0) show(engine({ op: "tick", now: Date.now() }));
}

const VERDICT_SUMMARIES = [
  ["Finished", (view) => `Referee: all ${view.log_length} entries check out. The result stands.`],
  ["TimedOut", () => "Referee: the time ran out. The master who did not answer loses."],
  ["Cheated", () => "Referee: a signed entry breaks the rules. Its master loses."],
];

function renderVerdict() {
  const box = $("verdict");
  box.hidden = !view.verdict;
  if (!view.verdict) return;
  const [, summary] = VERDICT_SUMMARIES.find(([kind]) => view.verdict.startsWith(kind));
  box.replaceChildren(summary(view), el("small", "", view.verdict));
}

function pip(element, amount) {
  const pip = el("span", "pip", String(amount));
  pip.style.background = `var(--${element})`;
  pip.title = `${amount} ${element} mana`;
  return pip;
}

function button(label, onClick, primary = false) {
  const element = el("button", primary ? "primary" : "", label);
  element.onclick = onClick;
  return element;
}

function el(tag, className = "", text = "") {
  const element = document.createElement(tag);
  if (className) element.className = className;
  if (text) element.textContent = text;
  return element;
}

// ---- start ----

for (const [select, preset] of [
  [$("deck-human"), "fire"],
  [$("deck-bot"), "earth"],
]) {
  select.append(...DEMO_ELEMENTS.map((element) => new Option(element[0].toUpperCase() + element.slice(1), element)));
  select.value = preset;
}
$("rules-hash").textContent = `${rules.name} · rules ${rulesHash.slice(0, 12)}`;
$("new-game").onclick = newGame;
setInterval(tickClocks, 250);
newGame();
