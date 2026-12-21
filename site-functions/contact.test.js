'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { validateLead, mailFor, SETUPS, INTERESTS, SIZES, USECASES } = require('./lib');
const { makeHandler, RATE_LIMIT_PER_HOUR } = require('./handler');

const good = () => ({
  name: 'Ada', email: 'ada@example.com', company: 'Acme', role: 'Architect',
  setup: 'Amazon OpenSearch Service', interest: 'demo', size: '', usecase: ['retrieval', 'commerce'],
  agent: 'an MCP client', message: 'Hello', consent: 'on', page: 'https://example.test/', website: '',
});

function fakeRes() {
  const r = { code: null, body: null, headers: {} };
  r.status = (c) => { r.code = c; return r; };
  r.json = (b) => { r.body = b; return r; };
  r.set = (k, v) => { r.headers[k] = v; return r; };
  return r;
}
function fakeStore({ allow = true, fail = false } = {}) {
  const s = { leads: [], mails: [], rateKeys: [] };
  s.incrementRate = async (key) => { s.rateKeys.push(key); return allow; };
  s.addLead = async (l) => { if (fail) throw new Error('boom'); s.leads.push(l); };
  s.queueMail = async (m) => { s.mails.push(m); };
  return s;
}
const run = async (store, req, env = {}) => {
  const res = fakeRes();
  await makeHandler({ store, env, now: () => 7200000 })(req, res);
  return res;
};
const post = (body, headers = {}) => ({ method: 'POST', body, headers });

test('testValidLeadPasses', () => {
  const r = validateLead(good());
  assert.equal(r.errors, undefined);
  assert.deepEqual(r.lead.usecase, ['retrieval', 'commerce']);
  assert.equal(r.lead.website, undefined);
});

test('testSingleUsecaseStringBecomesList', () => {
  assert.deepEqual(validateLead({ ...good(), usecase: 'financial' }).lead.usecase, ['financial']);
});

test('testMissingRequiredFieldsAreReported', () => {
  const { errors } = validateLead({ consent: 'on' });
  for (const f of ['name', 'email', 'company', 'role']) assert.ok(errors.includes(`${f} is required`), f);
});

test('testBadEmailUnknownChoicesAndMissingConsentRejected', () => {
  assert.ok(validateLead({ ...good(), email: 'not-an-email' }).errors.includes('email is not valid'));
  assert.ok(validateLead({ ...good(), setup: 'Mainframe' }).errors);
  assert.ok(validateLead({ ...good(), interest: 'buy' }).errors);
  assert.ok(validateLead({ ...good(), size: '5 PB' }).errors);
  assert.ok(validateLead({ ...good(), usecase: ['retrieval', 'hacking'] }).errors);
  assert.ok(validateLead({ ...good(), consent: '' }).errors.includes('consent is required'));
});

test('testTooLongFieldRejected', () => {
  assert.ok(validateLead({ ...good(), message: 'x'.repeat(4001) }).errors.includes('message is too long'));
});

test('testNonObjectBodyRejected', () => {
  for (const b of [null, 'x', 5, [1]]) assert.ok(validateLead(b).errors, String(b));
});

test('testFilledTrapFieldIsSpam', () => {
  assert.equal(validateLead({ ...good(), website: 'http://spam' }).spam, true);
});

test('testMailTextHasTheLeadsDetails', () => {
  const m = mailFor(validateLead(good()).lead, 'sales@example.test');
  assert.equal(m.to, 'sales@example.test');
  assert.match(m.message.subject, /demo from Acme/);
  assert.match(m.message.text, /ada@example\.com/);
});

test('testOnlyPostIsAccepted', async () => {
  const store = fakeStore();
  const res = await run(store, { method: 'GET', body: {}, headers: {} });
  assert.equal(res.code, 405);
  assert.equal(res.headers.Allow, 'POST');
  assert.equal(store.leads.length, 0);
});

test('testInvalidLeadAnswers400AndStoresNothing', async () => {
  const store = fakeStore();
  const res = await run(store, post({ ...good(), email: 'x' }));
  assert.equal(res.code, 400);
  assert.ok(res.body.errors.length > 0);
  assert.equal(store.leads.length, 0);
  assert.equal(store.rateKeys.length, 0);
});

test('testSpamLooksSuccessfulButStoresNothing', async () => {
  const store = fakeStore();
  const res = await run(store, post({ ...good(), website: 'http://spam' }), { LEADS_TO_EMAIL: 'a@b.co' });
  assert.equal(res.code, 200);
  assert.deepEqual(res.body, { ok: true });
  assert.equal(store.leads.length, 0);
  assert.equal(store.mails.length, 0);
});

test('testValidLeadIsStoredWithHashedAddressNotTheAddress', async () => {
  const store = fakeStore();
  const res = await run(store, post(good(), { 'x-forwarded-for': '203.0.113.9, 10.0.0.1' }), { IP_SALT: 's' });
  assert.equal(res.code, 200);
  assert.equal(store.leads.length, 1);
  const stored = JSON.stringify(store.leads[0]);
  assert.ok(!stored.includes('203.0.113.9'));
  assert.match(store.leads[0].ipHash, /^[0-9a-f]{24}$/);
  assert.equal(store.mails.length, 0); // no LEADS_TO_EMAIL set
});

test('testEmailIsQueuedOnlyWhenARecipientIsSet', async () => {
  const store = fakeStore();
  await run(store, post(good()), { LEADS_TO_EMAIL: 'sales@example.test' });
  assert.equal(store.mails.length, 1);
  assert.equal(store.mails[0].to, 'sales@example.test');
});

test('testRateLimitedAddressGets429AndNothingIsStored', async () => {
  const store = fakeStore({ allow: false });
  const res = await run(store, post(good()));
  assert.equal(res.code, 429);
  assert.equal(store.leads.length, 0);
  assert.ok(RATE_LIMIT_PER_HOUR >= 1);
});

test('testRateKeyChangesWithTheHourAndTheAddress', async () => {
  const a = fakeStore(), b = fakeStore();
  await run(a, post(good(), { 'fastly-client-ip': '1.1.1.1' }));
  await run(b, post(good(), { 'fastly-client-ip': '2.2.2.2' }));
  assert.notEqual(a.rateKeys[0], b.rateKeys[0]);
  assert.match(a.rateKeys[0], /-2$/); // now() = 2 hours
});

test('testOversizedBodyAnswers413', async () => {
  const res = await run(fakeStore(), post({ ...good(), junk: 'x'.repeat(21000) }));
  assert.equal(res.code, 413);
});

test('testStoreFailureAnswers500WithoutLeakingTheLead', async () => {
  const logged = [];
  const orig = console.error;
  console.error = (...a) => logged.push(a.join(' '));
  try {
    const res = await run(fakeStore({ fail: true }), post(good()));
    assert.equal(res.code, 500);
    assert.ok(!JSON.stringify(res.body).includes('ada@example.com'));
  } finally {
    console.error = orig;
  }
  // The log line carries the store's message, never the lead.
  assert.ok(logged.length > 0);
  assert.ok(logged.every((l) => !l.includes('Architect') && !l.includes('ada@example.com')));
});

// The form in ../site/index.html and the validator must agree on every choice, or real submissions get a 400.
test('testFormChoicesMatchTheValidator', () => {
  const html = fs.readFileSync(path.join(__dirname, '..', 'site', 'index.html'), 'utf8');
  const optionsOf = (name) => {
    const m = html.match(new RegExp(`<select name="${name}"[^>]*>([\\s\\S]*?)</select>`));
    assert.ok(m, `select ${name} not found`);
    return [...m[1].matchAll(/<option([^>]*)>([^<]*)<\/option>/g)]
      .filter((o) => !/disabled/.test(o[1]))
      .map((o) => { const v = o[1].match(/value="([^"]*)"/); return v ? v[1] : o[2].trim(); });
  };
  const same = (a, b, what) => assert.deepEqual([...a].sort(), [...b].sort(), what);
  same(optionsOf('setup'), SETUPS, 'setup');
  same(optionsOf('interest'), INTERESTS, 'interest');
  // The form's "Not sure" size option has value "" and is allowed by the validator as the empty choice.
  same(optionsOf('size').map((v) => (v === 'Not sure' ? '' : v)), SIZES, 'size');
  const boxes = [...html.matchAll(/name="usecase" value="([^"]+)"/g)].map((m) => m[1]);
  same(boxes, USECASES, 'usecase');
  for (const field of ['name', 'email', 'company', 'role', 'agent', 'message', 'website', 'consent']) {
    assert.ok(html.includes(`name="${field}"`), `form has no field ${field}`);
  }
});
