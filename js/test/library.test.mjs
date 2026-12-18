// The library against a fake adapter: a WebSocket server that answers as the adapter does.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { WebSocketServer } from 'ws';
import { connectForge, ForgeError, Question } from '../dist/index.js';

/** A fake adapter. `on(t, fn)` answers a message type; fn(m, ws) may send anything. */
async function fakeAdapter() {
  const server = createServer((req, res) => {
    if (req.url === '/cards.json') { res.end(JSON.stringify({ editions: [], types: [], cards: [{ name: 'Shock' }] })); return; }
    res.writeHead(404).end();
  });
  const wss = new WebSocketServer({ server });
  const handlers = new Map();
  const sockets = [];
  wss.on('connection', ws => {
    const s = { ws, got: [], hello: null };
    sockets.push(s);
    ws.on('message', d => {
      const m = JSON.parse(d.toString());
      s.got.push(m);
      if (m.t === 'hello') {
        s.hello = m;
        // A seat joining re-gets what it has open, before its welcome, as the adapter sends it.
        if (!m.server && fakeAdapter.openPrompt) ws.send(JSON.stringify(fakeAdapter.openPrompt));
        ws.send(JSON.stringify(m.server
          ? { type: 'welcome', server: true, protocol: 20, forge: '2.0.17-test', aiProfiles: ['Default'], portraits: [{ index: 0, url: '/portrait?i=0' }], forgeUserDir: '/forge' }
          : { type: 'welcome', protocol: 20, seat: m.seat, gameNo: 5, gameId: 'g5' }));
        return;
      }
      handlers.get(m.t)?.(m, ws, s);
    });
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const port = server.address().port;
  return {
    url: `http://127.0.0.1:${port}`, sockets,
    on: (t, fn) => handlers.set(t, fn),
    close: () => new Promise(r => { for (const c of wss.clients) c.terminate(); wss.close(); server.closeAllConnections(); server.close(r); }),
  };
}

const until = async (f, ms = 2000) => { const end = Date.now() + ms; for (;;) { const v = f(); if (v) return v; if (Date.now() > end) throw new Error('timed out'); await new Promise(r => setTimeout(r, 5)); } };

test('connecting reads what Forge has; card picture URLs point at the adapter', async () => {
  const a = await fakeAdapter();
  try {
    const forge = await connectForge(a.url);
    assert.equal(forge.version, '2.0.17-test');
    assert.deepEqual(forge.aiProfiles, ['Default']);
    assert.equal(forge.avatars[0].url, `${a.url}/portrait?i=0`);
    assert.equal(forge.dataFolder, '/forge');
    assert.equal(forge.cards.imageUrl('c:Shock|M19', { crop: true }), `${a.url}/img?key=c%3AShock%7CM19&crop=1`);
    assert.equal((await forge.cards.list()).cards[0].name, 'Shock');
    forge.close();
  } finally { await a.close(); }
});

test('two games started at once each get their own answer, whatever else the adapter sends', async () => {
  const a = await fakeAdapter();
  let table = 0;
  a.on('startGame', (m, ws) => {
    const t = ++table;
    // The adapter's notice that a game started goes to the app's connection too, without a ref.
    ws.send(JSON.stringify({ type: 'gameStarted', table: 99, seats: [] }));
    setTimeout(() => ws.send(JSON.stringify({ type: 'gameStarted', ref: m.ref, table: t, gameNo: t, gameId: `g${t}`, seats: [{ seat: 0, name: `P${t}` }] })), t === 1 ? 30 : 5);
  });
  try {
    const forge = await connectForge(a.url);
    const [g1, g2] = await Promise.all([forge.startGame({ seats: [{ deck: 'random' }] }), forge.startGame({ seats: [{ deck: 'random' }] })]);
    assert.deepEqual([g1.table, g2.table], [1, 2]);
    assert.equal(g1.seats[0].name, 'P1');
    const sent = a.sockets[0].got.find(m => m.t === 'startGame');
    assert.equal(sent.seats[0].player, 'ai', 'a seat is Forge\'s AI unless it says otherwise');
    forge.close();
  } finally { await a.close(); }
});

test('a refused request rejects with the adapter\'s code', async () => {
  const a = await fakeAdapter();
  a.on('startGame', (m, ws) => ws.send(JSON.stringify({ type: 'error', code: 'illegalDeck', message: 'Burn: too few cards', ref: m.ref })));
  try {
    const forge = await connectForge(a.url);
    await assert.rejects(forge.startGame({ seats: [{ deck: 'mine:Burn' }] }), e => e instanceof ForgeError && e.code === 'illegalDeck' && /too few/.test(e.message));
    forge.close();
  } finally { await a.close(); }
});

test('a seat gets its state, prompt and questions, and its buttons name the prompt they were pressed on', async () => {
  const a = await fakeAdapter();
  a.on('startGame', (m, ws) => ws.send(JSON.stringify({ type: 'gameStarted', ref: m.ref, table: 3, gameNo: 7, gameId: 'g7', seats: [] })));
  try {
    const forge = await connectForge(a.url);
    const game = await forge.startGame({ seats: [{ deck: 'random', player: 'human' }, { deck: 'random' }] });
    const seat = game.seat(0);
    assert.equal(game.seat(0), seat, 'the same Seat for the same index');
    await seat.ready();
    const s = await until(() => a.sockets.find(x => x.hello && !x.hello.server));
    assert.deepEqual([s.hello.seat, s.hello.table], [0, 3]);

    const events = [];
    seat.on('state', st => events.push(['state', st.me]));
    seat.on('prompt', p => events.push(['prompt', p.message]));
    let question;
    seat.on('question', q => { question = q; });
    s.ws.send(JSON.stringify({ type: 'state', key: 'state', me: 1, game: { turn: 1, players: [] } }));
    s.ws.send(JSON.stringify({ type: 'prompt', key: 'prompt', seq: 4, decision: 9, input: 'InputPassPriority', message: 'Main phase', ok: 'OK', okEnabled: true, cancel: '', cancelEnabled: false }));
    s.ws.send(JSON.stringify({ type: 'ask', key: 'ask:12', id: 12, kind: 'choose', message: 'Choose a mode', min: 1, max: 2, options: [{ i: 0, label: 'A' }, { i: 1, label: 'B' }, { i: 2, label: 'C' }] }));
    await until(() => question);
    assert.deepEqual(events, [['state', 1], ['prompt', 'Main phase']]);
    assert.equal(seat.prompt.input, 'InputPassPriority');
    assert.equal(seat.prompt.decision, undefined, 'the decision number stays inside the library');

    await seat.ok();
    await until(() => s.got.some(m => m.t === 'ok'));
    assert.deepEqual(s.got.find(m => m.t === 'ok'), { t: 'ok', decision: 9 });

    assert.throws(() => question.choose([0, 0]), /twice/);
    assert.throws(() => question.choose([5]), /no option 5/);
    assert.throws(() => question.choose([0, 1, 2]), /Choose 1 to 2/);
    assert.throws(() => question.confirm(true), /choose question/);
    question.choose([2, 0]);
    assert.throws(() => question.choose([1]), /already been answered/);
    await until(() => s.got.some(m => m.t === 'answer'));
    assert.deepEqual(s.got.find(m => m.t === 'answer'), { t: 'answer', id: 12, value: [2, 0] });

    s.ws.send(JSON.stringify({ type: 'answered', id: 12 }));
    await until(() => seat.questions.length === 0);
    forge.close();
    game.leave();
  } finally { await a.close(); }
});

test('questions check their answers before the adapter does', () => {
  const sent = [];
  const q = kind => new Question({ id: 1, kind, message: '', amount: 4, maySkip: false, options: [{ i: 0, label: 'a' }, { i: 1, label: 'b' }], numbers: { min: 0, max: 20 } }, v => sent.push(v));
  q('assign').assign([3, 1]);
  assert.throws(() => q('assign').assign([3, 0]), /Assign all 4/);
  assert.throws(() => q('assign').assign('skip'), /can't be skipped/);
  q('order').order([1, 0]);
  assert.throws(() => q('order').order([1]), /every option/);
  q('confirm').confirm(false);
  q('choose').chooseNumber(12);
  assert.throws(() => q('choose').chooseNumber(21), /0 to 20/);
  q('input').input(null);
  q('reveal').done();
  assert.deepEqual(sent, [[3, 1], [1, 0], [1], { number: 12 }, null, []]);
});

test("a seat gets the prompt it already had open when it joins", async () => {
  fakeAdapter.openPrompt = { type: 'prompt', key: 'prompt', seq: 1, decision: 3, input: 'InputConfirm', message: 'Play or draw?', ok: 'Play', okEnabled: true, cancel: 'Draw', cancelEnabled: true };
  const a = await fakeAdapter();
  a.on('startGame', (m, ws) => ws.send(JSON.stringify({ type: 'gameStarted', ref: m.ref, table: 1, gameNo: 1, gameId: 'g1', seats: [] })));
  try {
    const forge = await connectForge(a.url);
    const game = await forge.startGame({ seats: [{ deck: 'random', player: 'human' }] });
    const seat = game.seat(0);
    const prompts = [];
    seat.on('prompt', p => prompts.push(p.message));
    await seat.ready();
    await until(() => prompts.length);
    assert.deepEqual(prompts, ['Play or draw?']);
    await seat.ok();
    const s = await until(() => a.sockets.find(x => x.hello && !x.hello.server));
    await until(() => s.got.some(m => m.t === 'ok'));
    assert.deepEqual(s.got.find(m => m.t === 'ok'), { t: 'ok', decision: 3 });
    game.leave();
    forge.close();
  } finally { fakeAdapter.openPrompt = null; await a.close(); }
});

test("a mode's game starts on the player seat, and a refused start rejects", async () => {
  const a = await fakeAdapter();
  let refuse = false;
  a.on('startPuzzle', (m, ws) => {
    if (refuse) { ws.send(JSON.stringify({ type: 'error', code: 'setupFailed', message: 'No such puzzle.' })); return; }
    const seat = a.sockets.find(x => x.hello && !x.hello.server && x.hello.seat === 0);
    seat.ws.send(JSON.stringify({ type: 'started', gameNo: 8, gameId: 'g8' }));
  });
  try {
    const forge = await connectForge(a.url);
    const game = await forge.puzzles.start('PS_1');
    assert.equal(game.table, 0);
    assert.equal(game, forge.game(0), 'the main table is one Game');
    assert.equal(forge.player.gameNo, 8);
    refuse = true;
    await assert.rejects(forge.puzzles.start('nope'), e => e.code === 'setupFailed');
    forge.close();
  } finally { await a.close(); }
});

test('a message that comes to both connections is heard once', async () => {
  const a = await fakeAdapter();
  try {
    const forge = await connectForge(a.url);
    const runs = [];
    forge.limited.on('run', r => runs.push(r.round));
    await forge.player.ready();
    const seat = a.sockets.find(x => x.hello && !x.hello.server);
    const run = JSON.stringify({ type: 'limitedRun', key: 'limitedRun', round: 2, rounds: 3, played: true });
    a.sockets[0].ws.send(run);
    seat.ws.send(run);
    await until(() => runs.length);
    await new Promise(r => setTimeout(r, 50));
    assert.deepEqual(runs, [2]);
    forge.close();
  } finally { await a.close(); }
});

test('a draft with several people seats its people in order and ends with over', async () => {
  const a = await fakeAdapter();
  let advances = 0;
  a.on('startTableDraft', (m, ws) => {
    assert.deepEqual(m.seats, [{ seat: 0 }, { ai: true }, { seat: 1, build: true }]);
    assert.deepEqual(m.here, [0, 1]);
    assert.equal(m.setup.product, 'Core Set 2020');
    ws.send(JSON.stringify({ type: 'tableDraftReady', id: 'd1', seats: [0, -1, 1], product: 'Core Set 2020' }));
  });
  a.on('podAdvance', (m, ws) => ws.send(JSON.stringify(++advances < 2 ? { type: 'podAdvance', ref: m.ref, view: { round: 1, seats: [] } } : { type: 'podAdvance', ref: m.ref, over: true })));
  try {
    const forge = await connectForge(a.url);
    const draft = await forge.drafts.start({ pool: 'Block', product: 'Core Set 2020', drafters: [{ player: 'human' }, { player: 'ai' }, { player: 'human', buildDeck: true }] });
    assert.deepEqual(draft.seats, [0, -1, 1]);
    assert.equal((await draft.advance()).round, 1);
    assert.deepEqual(await draft.advance(), { over: true });
    forge.close();
  } finally { await a.close(); }
});

test("a player's app plays through an app's server: the relay passes, refuses, changes and carries the app's own messages", async () => {
  const { ForgeRelay } = await import('../dist/index.js');
  const a = await fakeAdapter();
  a.on('card', (m, ws) => ws.send(JSON.stringify({ type: 'state', key: 'state', me: 0, game: { turn: 1, clicked: m.id } })));
  // The app's server: a WebSocket server whose sockets go to the relay.
  const server = createServer();
  const wss = new WebSocketServer({ server });
  const relay = new ForgeRelay(a.url);
  const seen = [];
  relay.onHello(p => { p.data.name = 'Ann'; });
  relay.intercept('concede', (m, p, decide) => decide.refuse('notNow', 'Not in this format.'));
  relay.transform('state', m => { m.game.note = 'added'; });
  relay.app.on('chat', (body, p, reply) => { seen.push([p.data.name, p.seat, body]); reply({ ok: true }); });
  wss.on('connection', ws => relay.accept(ws));
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const url = `http://127.0.0.1:${server.address().port}`;
  try {
    const forge = await connectForge(url, { seat: 1 });
    assert.equal(a.sockets.at(-1).hello.seat, 1, 'the hello went on to the adapter');
    const states = [];
    forge.player.on('state', s => states.push(s));
    await forge.player.clickCard(22);
    await until(() => states.length);
    assert.deepEqual(states[0].game, { turn: 1, clicked: 22, note: 'added' });
    // A refused action never reaches the adapter, and the player hears why.
    const messages = [];
    forge.player.on('message', m => messages.push(m));
    await forge.player.concede();
    await until(() => messages.length);
    assert.equal(messages[0].title, 'notNow');
    assert.ok(!a.sockets.at(-1).got.some(m => m.t === 'concede'));
    // The app's own messages go to the app's server, never to the adapter.
    assert.deepEqual(await forge.app.request('chat', { text: 'hi' }), { ok: true });
    assert.deepEqual(seen, [['Ann', 1, { text: 'hi' }]]);
    assert.ok(!a.sockets.at(-1).got.some(m => m.t === 'app'));
    const heard = [];
    forge.app.on('lobby', b => heard.push(b));
    relay.app.broadcast('lobby', { open: true });
    await until(() => heard.length);
    assert.deepEqual(heard, [{ open: true }]);
    forge.close();
  } finally { for (const c of wss.clients) c.terminate(); wss.close(); server.closeAllConnections(); await new Promise(r => server.close(r)); await a.close(); }
});
