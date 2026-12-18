// What Forge sends, as plain data. Field meanings are in the adapter's protocol
// (docs/adapter-protocol.md); the comments here say what each is for.

/** Forge's phase names, in turn order. */
export type Phase =
  | 'UNTAP' | 'UPKEEP' | 'DRAW' | 'MAIN1'
  | 'COMBAT_BEGIN' | 'COMBAT_DECLARE_ATTACKERS' | 'COMBAT_DECLARE_BLOCKERS'
  | 'COMBAT_FIRST_STRIKE_DAMAGE' | 'COMBAT_DAMAGE' | 'COMBAT_END'
  | 'MAIN2' | 'END_OF_TURN' | 'CLEANUP';

/** A zone's name. */
export type ZoneName = 'Hand' | 'Library' | 'Battlefield' | 'Graveyard' | 'Exile' | 'Command' | 'Stack' | string;

/** A mana letter: white, blue, black, red, green, colorless. */
export type ManaColor = 'W' | 'U' | 'B' | 'R' | 'G' | 'C';

/** A keyword a card has now, with Forge's reminder text. */
export interface Keyword {
  /** The keyword's name. */
  name: string;
  /** Forge's reminder text for it. */
  reminder?: string;
}

/**
 * A card. A card the seat may not see has only `id`, `hidden`, `tapped`, `controller`, `zone`
 * and `attachedTo`.
 */
export interface Card {
  /** Forge's id for the card. It stays the same while the card is in public zones. */
  id: number;
  /** Whether the seat may not see the card. */
  hidden?: boolean;
  /** Whether the card is tapped. */
  tapped?: boolean;
  /** The player id of the card's controller. */
  controller?: number;
  /** The player id of the card's owner. */
  owner?: number;
  /** The zone the card is in. */
  zone?: ZoneName;
  /** The id of the card this one is attached to. */
  attachedTo?: number;
  /** The name Forge shows for the card: the flavor name, for a printing that has one. */
  name?: string;
  /** The real card's name, when `name` is a flavor name. */
  oracleName?: string;
  /** The mana cost, as `{2}{G}`. */
  cost?: string;
  /** The type line. */
  type?: string;
  /** Forge's rules text for the card. */
  text?: string;
  /** The printing's set code. */
  set?: string;
  /** The printing's rarity, Forge's CardRarity name: `Common`, `Uncommon`, `Rare`, `MythicRare`... */
  rarity?: string;
  /** Forge's image key: pass it to `forge.cards.imageUrl`. */
  img?: string;
  /** The power now. */
  power?: number;
  /** The toughness now. */
  toughness?: number;
  /** The printed power. Absent for tokens. */
  basePower?: number;
  /** The printed toughness. Absent for tokens. */
  baseToughness?: number;
  /** The counters on the card, by name. */
  counters?: Record<string, number>;
  /** The keywords the card has now. */
  keywords?: Keyword[];
  /** The damage marked on the card. */
  damage?: number;
  /** Came under its controller's control this turn. */
  sick?: boolean;
  /** Whether the card is a token. */
  token?: boolean;
  /** Whether the card is face down. Its other fields are then its face-down face's. */
  faceDown?: boolean;
  /** The face a face-down card hides, to a seat allowed to look at it. */
  face?: Partial<Card>;
  /** Why an exiled card waits to be played or come back. */
  exiledFor?: 'suspend' | 'adventure' | 'foretold' | 'plotted' | 'warp' | 'playable';
  /** What a card in the command zone is. */
  piece?: 'commander' | 'plane' | 'phenomenon' | 'scheme' | 'ongoingScheme' | 'avatar' | 'planarDie' | 'dungeon' | 'emblem' | 'rules' | 'effect' | 'card';
  [field: string]: unknown;
}

/** What Forge is waiting for a player to decide, as everyone at the table may see it. */
export interface Waiting {
  /** The kind of decision, as a code. It never names the prompt's text or cards. */
  for: 'priority' | 'mulligan' | 'pay' | 'targets' | 'attack' | 'block' | 'choose' | 'confirm' | 'order' | 'assign' | 'scry' | 'surveil' | 'look' | 'decide';
  /** How long this decision has taken so far, in milliseconds. */
  ms: number;
}

/** A player in the game, as the seat may see them. */
export interface Player {
  /** The player's id. */
  id: number;
  /** The player's name in the game. */
  name: string;
  /** Whether Forge's AI plays this player. */
  ai: boolean;
  /** The player's life total. */
  life: number;
  /** Maximum hand size; absent when unlimited. */
  maxHand?: number;
  /** Whether Forge is waiting on this player to act or pass. */
  priority: boolean;
  /** Whether the player has lost the game. */
  lost: boolean;
  /** Counters on the player: Poison, Energy, Experience... */
  counters?: Record<string, number>;
  /** How many cards are in each zone. */
  counts: Record<ZoneName, number>;
  /** The cards in each zone that this seat may see. A library shows at most its top card. */
  zones: Record<ZoneName, Card[]>;
  /** The mana pool, by letter. */
  mana: Partial<Record<ManaColor, number>>;
  /** The player ids of this player's opponents. Anyone else is a teammate. */
  opponents: number[];
  /** In commander games: the ids of this player's commander cards. */
  commanders?: number[];
  /** How often each commander was cast, by commander card id. */
  commanderCasts?: Record<string, number>;
  /** The commander damage this player has taken, by commander card id. */
  commanderDamage?: Record<string, number>;
  /** URL of the player's picture. */
  avatar?: string;
  /** Whether `avatar` is pixel art (an Adventure sprite), to draw without smoothing. */
  pixelArt?: boolean;
  /** What Forge waits on this player to decide. Absent for Forge's AI, and when nothing is waited on. */
  waiting?: Waiting;
  [field: string]: unknown;
}

/** An item on the stack. The first item is the top. */
export interface StackItem {
  /** The item's id, for `seat.clickStackItem`. */
  id: number;
  /** Forge's text for the item, as `Flesh to Dust - Destroy target creature.` */
  text: string;
  /** A spell (a copy of a spell too), an activated ability or a triggered ability. */
  kind: 'spell' | 'activated' | 'triggered';
  /** The player id of the item's controller. */
  controller: number;
  /** The card the item comes from. */
  source?: Card;
  /** Targets as `card:<id>` or `player:<id>`. */
  targets?: string[];
  /** For `alwaysPass`: Forge's key for passing on this ability every time. */
  yieldKey?: string;
  /** Whether this seat always passes on this ability. */
  autoYield?: boolean;
}

/** What the current prompt accepts. */
export interface Selection {
  /** Cards and players a click would select, as `card:<id>` or `player:<id>`. */
  targets?: string[];
  /** What is already selected. */
  chosen?: string[];
  /** Ids of cards with something to do now: castable, playable, activatable. */
  actionable?: number[];
  /** Ids of cards with a mana ability usable now, on a priority prompt. */
  mana?: number[];
  /** Whether `undo()` would undo something now. */
  undo?: boolean;
  /** The fewest the prompt needs selected. */
  min?: number;
  /** The most the prompt takes. */
  max?: number;
}

/** A yield the seat holds: Forge passes priority for it until this. */
export type Yield =
  | {
    /** Until the end of the turn. */
    until: 'turn';
  }
  | {
    /** Until the stack is empty. */
    until: 'stack';
  }
  | {
    /** Until a step of a player's turn. */
    until: 'step';
    /** The player whose turn it is then. */
    player: number;
    /** The step. */
    phase: Phase;
  };

/** An attacking creature in combat. */
export interface Attacker {
  /** The attacking card's id. */
  card: number;
  /** What it attacks, as `player:<id>` or `card:<id>`. */
  defender: string;
  /** The ids of the creatures blocking it. While blockers are declared, the ones chosen so far. */
  blockers: number[];
}

/** The whole game, as one seat may see it. */
export interface GameState {
  /** The turn number. */
  turn: number;
  /** The current phase or step. */
  phase: Phase;
  /** The active player's id. With shared team turns, the team's lead. */
  activePlayer: number;
  /** Players whose turn it is: the active player, and their teammates in a shared-turn game. */
  activeTeam: number[];
  /** Whether the game has ended. */
  gameOver: boolean;
  /** Whether the players are still taking mulligans. */
  mulligan: boolean;
  /** Every player in the game. */
  players: Player[];
  /** The stack, top first. */
  stack: StackItem[];
  /** The combat going on. */
  combat?: {
    /** Each attacker, what it attacks and its blockers. */
    attackers: Attacker[];
  };
  /** What the current prompt accepts. */
  selection?: Selection;
  /** The last entries of Forge's game log, oldest first. */
  log: string[];
  /** The mana put towards the cost being paid now, by letter. */
  paying?: Partial<Record<ManaColor, number>>;
  /** Passing now would lose floating mana. */
  manaLost?: boolean;
  /** The yield the seat holds, or null for none. */
  yield?: Yield | null;
  /** The `yieldKey`s of the abilities the seat always passes on. */
  autoYields?: string[];
  /** The game's variant codes: `archenemy`, `planechase`... */
  variants?: string[];
  /** In a game of one of Forge's puzzles: the puzzle, with the fields of a `Puzzle`. */
  puzzle?: unknown;
  /** A battle backdrop's URL (Adventure duels). */
  background?: string;
  [field: string]: unknown;
}

/** A seat's view: the game, and which player the seat is. */
export interface SeatState {
  /** The seat's player id, or null when the seat has no player in the game. */
  me: number | null;
  /** The game, as this seat may see it. */
  game: GameState;
}

/** Forge's current input for the seat: what its buttons and clicks do now. */
export interface Prompt {
  /** Forge's input class: `InputPassPriority`, `InputAttack`, `InputBlock`, `InputPayMana`... null when it isn't this seat's decision. */
  input: string | null;
  /** Forge's text for the prompt. */
  message: string;
  /** The first button's label. */
  ok: string;
  /** Whether the first button is enabled. */
  okEnabled: boolean;
  /** The second button's label. */
  cancel: string;
  /** Whether the second button is enabled. */
  cancelEnabled: boolean;
  /** The card the prompt is about, when there is one. */
  card?: Card;
  /** Cards an effect's yes-or-no question is about. */
  cards?: Card[];
  /** On the keep-or-mulligan prompt: the cards kept, and how many then go to the bottom. */
  mulligan?: {
    /** How many cards the player keeps by keeping now. */
    keep: number;
    /** How many of those then go to the bottom of the library. */
    bottom: number;
  };
  [field: string]: unknown;
}

/** What a question asks for. Each kind has its own answer method on `Question`. */
export type QuestionKind = 'choose' | 'confirm' | 'option' | 'order' | 'assign' | 'input' | 'reveal' | 'sideboard';

/** One option of a question. */
export interface QuestionOption {
  /** The option's index, as an answer gives it. */
  i: number;
  /** Forge's text for the option. */
  label: string;
  /** A card or player on the board it stands for, as `card:<id>` or `player:<id>`. */
  ref?: string;
  /** The card, when the option is a card the seat may see. */
  card?: Card;
  /** For an assign question: lethal damage for this target. */
  lethal?: number;
  /** For an assign question: the most this target may get. */
  max?: number;
  /** For an option that is an ability (the triggers an `order` question puts on the stack): the ability. */
  ability?: {
    /** The ability's text. */
    text: string;
    /** Whether it is a spell's own ability. */
    spell?: boolean;
    /** The card it comes from. Absent when the seat may not see it. */
    source?: Card;
  };
}

/** The raw question as Forge sends it. `Question` wraps it with answer methods. */
export interface QuestionData {
  /** The question's id. A question asked again after a refused answer has a new one. */
  id: number;
  /** What the question asks for. */
  kind: QuestionKind;
  /** Forge's text for the question. */
  message: string;
  /** The fewest options a `choose` answer may pick. */
  min?: number;
  /** The most options a `choose` answer may pick. */
  max?: number;
  /** The options, in index order. */
  options: QuestionOption[];
  /** Questions drawn specially: `scry`, `surveil`, `libraryTop`, `x`. */
  purpose?: string;
  /** The card the question is about, when there is one. */
  card?: Card;
  /** The card the question comes from: for combat damage, the creature dealing it. */
  source?: Card;
  /** Cards Forge reveals along with the choice. */
  revealed?: Card[];
  /** For assign: the total to assign. */
  amount?: number;
  /** For assign: the rules of Forge's own damage dialog. */
  rules?: {
    /** Whether this is combat damage. */
    combat?: boolean;
    /** The last option is the defending player, planeswalker or battle. It gets damage only when every blocker has lethal damage. */
    defender?: boolean;
    /** Each blocker needs lethal damage before the next gets any. */
    ordered?: boolean;
    /** Any split is allowed. */
    free?: boolean;
    /** Every target gets at least 1. */
    atLeastOne?: boolean;
  };
  /** For assign: whether `'skip'` is allowed. Forge asks about the other attackers first and comes back to this one. */
  maySkip?: boolean;
  /** Why the last answer was refused. */
  error?: string;
  /** For a number question: the most mana the seat can pay. */
  affordable?: number;
  /** For a spell's X: how much X is worth paying, by the card's own hint to Forge's AI. */
  useful?: number;
  /** For a number question: any whole number in this range may be answered. */
  numbers?: {
    /** The smallest number allowed. */
    min: number;
    /** The largest number allowed. */
    max: number;
  };
  /** For input: the starting text. */
  initial?: string;
  /** For input: whether a whole number is needed. */
  numeric?: boolean;
  /** For sideboard: the main deck and sideboard, each card with `count`, the copies the player has, and `main`, those in the main deck last game. */
  cards?: (Card & {
    /** The copies the player has. */
    count: number;
    /** Those in the main deck last game. */
    main: number;
  })[];
  /** For sideboard: the main deck's size last game. */
  mainSize?: number;
  [field: string]: unknown;
}

/** A message from Forge to the player. `flash` means a click wasn't allowed. */
export interface ForgeMessage {
  /** `info`, `error`, or `flash` when a click wasn't allowed. */
  kind: 'info' | 'error' | 'flash';
  /** The message's title. */
  title?: string;
  /** The message's text. */
  message: string;
}

/** A roll of dice. */
export interface DiceRoll {
  /** The id of the player who rolled. Absent when the adapter can't tell. */
  player?: number;
  /** How many sides each die has. */
  sides: number;
  /** The natural results, in the order rolled, before any are ignored or changed. */
  results?: number[];
  /** The planar die's result. */
  planar?: 'planeswalk' | 'chaos' | 'blank';
}

/** How a game ended, for one seat. */
export interface GameResult {
  /** The winning player's name. In a team game it may be a teammate's. */
  winner?: string;
  /** Whether this seat won. */
  won: boolean;
  /** Whether the game ended in a draw. */
  draw?: boolean;
  /** The winning team, in team games. */
  winningTeam?: number;
  /** The turn the game ended on. */
  turn: number;
  /** For a match of several games. */
  match?: {
    /** The match's length: the best of this many games. */
    games: number;
    /** The games played, this one included. */
    played: number;
    /** The games this seat's player has won. */
    won: number;
    /** The games this seat's player has lost. */
    lost: number;
    /** The games drawn, when there are any. */
    draws?: number;
    /** Whether the match is over. */
    over: boolean;
  };
}

/** A seat of a game, as Forge has it. */
export interface SeatInfo {
  /** The seat's index. */
  seat: number;
  /** The player's name in the game. */
  name: string;
  /** Whether a person plays the seat through the library (`human`) or Forge's AI does (`ai`). */
  player: 'human' | 'ai';
  /** The deck's name. */
  deck: string;
  /** Whether a connection is on this human seat. */
  connected?: boolean;
  /** How Forge's AI plays this seat: one of `forge.aiProfiles`. */
  aiProfile?: string;
  [field: string]: unknown;
}

// ---------- Decks ----------

/** A section of a deck. */
export type Section = 'Commander' | 'Main' | 'Sideboard';

/** A card line in a deck. Without `set`, Forge's default printing; without `art`, its default picture. */
export interface DeckCard {
  /** The card's name. */
  name: string;
  /** The printing's set code. */
  set?: string;
  /** Forge's art index within the set: 1, 2... for a set with several pictures of the card. */
  art?: number;
  /** How many copies. */
  count: number;
}

/** A deck given as its cards. */
export interface Decklist {
  /** The deck's name. */
  name: string;
  /** The cards, by section. */
  sections: Partial<Record<Section, DeckCard[]>>;
  /** The deck's Forge tags. What they mean is the app's. */
  tags?: string[];
  /** The deck's Forge comment. */
  comment?: string | null;
}

/** A deck in Forge's deck list. */
export interface DeckListing {
  /** The deck's id, for `forge.decks.get` and a seat's `deck`. */
  id: string;
  /** The deck's name. */
  name: string;
  /** Where it comes from: Forge's preconstructed decks, the player's own decks... */
  source: string;
  /** `commander` for a deck with a commander, else `constructed`. */
  format: string;
  /** Formats it is legal in, by Forge's checks. */
  legal: string[];
  /** The formats the deck is for: its folder's kind for the player's own decks, else its `format`. */
  formats: string[];
  /** The deck's colours, as letters. */
  colors?: string;
  /** How many cards it has. */
  cards?: number;
  /** Its commanders' names. */
  commanders?: string[];
  /** The card to show for the deck: the commander when there is one. */
  keyCard?: {
    /** The card's name. */
    name: string;
    /** The printing's set code. */
    set?: string;
  };
  /** One of the player's own decks, which can be saved over and deleted. */
  editable?: boolean;
  /** For the player's own decks: when the file was last written, in milliseconds since 1970. */
  modified?: number;
  /** The deck file's tags. */
  tags?: string[];
  /** The deck file's comment. */
  comment?: string;
  /** For a deck of an Adventure save (source `Campaign`): which save and character. */
  campaign?: CampaignInfo;
  [field: string]: unknown;
}

/** Which Adventure save and character a campaign deck belongs to. */
export interface CampaignInfo {
  /** The save: its world and file without `.sav`, as `Shandalar/1_save_slot`. */
  save: string;
  /** The deck's slot in the save, from 0. */
  index: number;
  /** The save as Adventure lists it, as `Slot 1 · Waste Map`. */
  label: string;
  /** The character's name. */
  character: string;
  /** The URL of the character's portrait (pixel art: draw it without smoothing). */
  portrait: string;
}

/** What a campaign deck's editor needs, on `decks.get` of a campaign deck. */
export interface CampaignDetails extends CampaignInfo {
  /** The save file's time: send it back with `decks.saveCampaign`. */
  version: number;
  /** True while the Adventure the adapter started runs. The adapter won't save then: call `adventure.saveAndQuit()` first. */
  adventureOpen: boolean;
  /** How many of each card the character owns, by name. */
  owned: Record<string, number>;
}

/** A card in a deck or the card list, with what an editor shows. */
export interface CardDetails {
  /** The real card's name, which decks use. */
  name: string;
  /** The printing's set code. */
  set?: string;
  /** Forge's art index within the set: 1, 2... for a set with several pictures of the card. */
  art?: number;
  /** The collector number, when Forge has one. */
  number?: string;
  /** Forge's image key for the printing: pass it to `forge.cards.imageUrl`. */
  img?: string;
  /** The type line. */
  type?: string;
  /** Forge's mana cost, as `{2}{W}{U}`; empty for a card with none. */
  cost?: string;
  /** The Oracle text; absent for a card with none. */
  text?: string;
  /** A creature's power/toughness (`2/2`) or a planeswalker's starting loyalty (`4`). */
  pt?: string;
  /** The mana value. */
  mv?: number;
  /** The card's colours, as letters. */
  colors?: string;
  /** The card's colour identity, as letters. */
  identity?: string;
  /** The printing's rarity, Forge's CardRarity name: `Common`, `Uncommon`, `Rare`, `MythicRare`... */
  rarity?: string;
  /** How many copies. */
  count?: number;
  [field: string]: unknown;
}

/** A deck opened with all its cards' details. */
export interface DeckDetails {
  /** The deck's id. Absent for a deck the app keeps itself. */
  id?: string;
  /** The deck's name. */
  name: string;
  /** Where the deck comes from, as in the deck list. Absent for a deck the app keeps itself. */
  source?: string;
  /** Its folder's kind for the player's own decks, else `commander` or `constructed`. */
  kind: string;
  /** Whether it is one of the player's own decks, which can be saved over. */
  editable: boolean;
  /** The formats the deck is for, as in the deck list. */
  formats: string[];
  /** The cards, by section, with their details. A card in two printings is two entries. */
  sections: Partial<Record<Section, CardDetails[]>>;
  /** The deck file's tags. */
  tags?: string[];
  /** The deck file's comment. */
  comment?: string;
  /** Tokens the deck's cards make. */
  tokens?: DeckToken[];
  [field: string]: unknown;
  /** For a campaign deck: its save, character and what the character owns. */
  campaign?: CampaignDetails;
}

/** A token a deck's cards make. */
export interface DeckToken {
  /** Forge's token script, as `b_2_2_zombie`. */
  script: string;
  /** The token's name, as `Zombie`. */
  name: string;
  /** The picture of Forge's default printing, for `cards.imageUrl`. */
  img?: string;
}

/** One printing of a token. */
export interface TokenPrinting {
  /** The set's code. */
  set: string;
  /** The collector number in that set. */
  number: string;
  /** The picture, for `cards.imageUrl`. */
  img: string;
  /** The set's name. */
  setName?: string;
  /** The set's release date. */
  released?: string;
}

/** One of Forge's checks of a deck. */
export interface DeckCheck {
  /** The code of the kind or format checked. */
  format: string;
  /** The kind's or format's name. */
  name: string;
  /** `deck`: a kind's deck rules (size, copies, commanders). `cards`: a format's card pool and bans. */
  rules: 'deck' | 'cards';
  /** Whether the deck passes. */
  legal: boolean;
  /** Forge's own text for what is wrong. */
  problem?: string;
  /** For `deck` rules: the main deck's size under them, commanders not counted. */
  main?: {
    /** The fewest cards. */
    min: number;
    /** The most cards, when there is a limit. */
    max?: number;
  };
}

/** A card line's printing as Scryfall knows it. */
export interface ScryfallPrinting {
  /** The card's name. */
  name: string;
  /** Scryfall's set code. Absent where Forge has none. */
  set?: string;
  /** The collector number. Absent where Forge has none. */
  number?: string;
  /** How many copies the line has. */
  count: number;
}

/** Forge's checks of a deck, with its facts. */
export interface DeckCheckResult {
  /** With `lines`: the deck as it would be saved, line by line, with its facts. */
  lines?: Record<string, unknown>;
  /** How many cards are in each section. */
  counts: Partial<Record<Section, number>>;
  /** The commanders' colour identity. */
  identity?: string;
  /** Forge's checks: each kind's deck rules, then each of Forge's formats. */
  checks: DeckCheck[];
  /** The tokens the deck's cards make. */
  tokens?: DeckToken[];
  /** The deck's facts, for rules of the app's own. */
  rules?: DeckFacts;
  /** Each card line's printing as Scryfall knows it, keyed by the line as `name|set|art`. */
  printings?: Record<string, ScryfallPrinting>;
  [field: string]: unknown;
}

/** What Forge knows of a deck and its cards, for an app's own deck rules. */
export interface DeckFacts {
  /** The deck's id, for a listed deck. */
  id?: string;
  /** Names this version of the deck. */
  hash?: string;
  /** The deck's kind: `constructed`, `commander`... */
  kind: string;
  /** The deck file's tags. */
  tags?: string[];
  /** The codes Forge checked: each kind's deck rules, then the formats. */
  checked?: string[];
  /** Forge's problem for each check that fails. */
  forge?: Record<string, string>;
  /** The main deck and commanders, by name, with counts. */
  cards: Partial<Record<Section, {
    /** The card's name. */
    name: string;
    /** How many copies. */
    count: number;
  }[]>>;
  /** Each card's facts, by name, as the card list's `f`, with its colour `identity`. */
  facts: Record<string, Record<string, unknown>>;
  [field: string]: unknown;
}

/** A printing of a card. */
export interface Printing extends CardDetails {
  /** The set's name. */
  setName?: string;
  /** The set's release date. */
  released?: string;
}
