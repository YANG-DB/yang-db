// The request handler, with its dependencies passed in so tests need no Firebase.
//   store: { incrementRate(key, limit) -> Promise<boolean allowed>, addLead(lead) -> Promise, queueMail(mail) -> Promise }
//   env:   { LEADS_TO_EMAIL, IP_SALT }
'use strict';

const crypto = require('node:crypto');
const { validateLead, mailFor } = require('./lib');

const RATE_LIMIT_PER_HOUR = 5;
const MAX_BODY_CHARS = 20000;

function clientIp(req) {
  const h = req.headers || {};
  return h['fastly-client-ip'] || String(h['x-forwarded-for'] || '').split(',')[0].trim() || req.ip || 'unknown';
}

function makeHandler({ store, env, now = () => Date.now() }) {
  return async function contact(req, res) {
    if (req.method !== 'POST') {
      res.set('Allow', 'POST');
      return res.status(405).json({ ok: false, error: 'POST only' });
    }
    const body = req.body;
    if (JSON.stringify(body || {}).length > MAX_BODY_CHARS) return res.status(413).json({ ok: false, error: 'too large' });

    const result = validateLead(body);
    if (result.spam) return res.status(200).json({ ok: true }); // look successful; store nothing
    if (result.errors) return res.status(400).json({ ok: false, errors: result.errors });

    try {
      // The raw address is never stored: only a salted hash, for the hourly limit and to spot repeats.
      const ipHash = crypto.createHash('sha256').update(`${env.IP_SALT || ''}|${clientIp(req)}`).digest('hex').slice(0, 24);
      const hour = Math.floor(now() / 3600000);
      if (!(await store.incrementRate(`${ipHash}-${hour}`, RATE_LIMIT_PER_HOUR))) {
        return res.status(429).json({ ok: false, error: 'too many requests, try again later' });
      }
      await store.addLead({ ...result.lead, ipHash });
      if (env.LEADS_TO_EMAIL) await store.queueMail(mailFor(result.lead, env.LEADS_TO_EMAIL));
      return res.status(200).json({ ok: true });
    } catch (e) {
      console.error('contact: store failed:', e && e.message); // the message only: never the lead
      return res.status(500).json({ ok: false, error: 'could not save, try again later' });
    }
  };
}

module.exports = { makeHandler, RATE_LIMIT_PER_HOUR };
