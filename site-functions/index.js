// Firebase entry point: wires the handler to Firestore. Behind Hosting, /api/contact is rewritten to this function
// (see README.md), so the page posts to its own origin and needs no CORS.
'use strict';

const { onRequest } = require('firebase-functions/v2/https');
const { defineString } = require('firebase-functions/params');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue, Timestamp } = require('firebase-admin/firestore');
const { makeHandler } = require('./handler');

initializeApp();
const db = getFirestore();
const LEADS_TO_EMAIL = defineString('LEADS_TO_EMAIL', { default: '' });
const IP_SALT = defineString('IP_SALT', { default: '' });

const store = {
  // One counter document per (hashed address, hour); `expiresAt` lets a Firestore TTL policy delete them.
  async incrementRate(key, limit) {
    const ref = db.collection('rate').doc(key);
    return db.runTransaction(async (t) => {
      const snap = await t.get(ref);
      const n = (snap.exists ? snap.data().n : 0) + 1;
      if (n > limit) return false;
      t.set(ref, { n, expiresAt: Timestamp.fromMillis(Date.now() + 2 * 3600000) });
      return true;
    });
  },
  addLead: (lead) => db.collection('leads').add({ ...lead, createdAt: FieldValue.serverTimestamp() }),
  // Read by the "Trigger Email from Firestore" extension (collection `mail`), if it is installed.
  queueMail: (mail) => db.collection('mail').add(mail),
};

exports.contact = onRequest({ region: 'us-central1', maxInstances: 3, memory: '256MiB' }, (req, res) =>
  makeHandler({ store, env: { LEADS_TO_EMAIL: LEADS_TO_EMAIL.value(), IP_SALT: IP_SALT.value() } })(req, res));
