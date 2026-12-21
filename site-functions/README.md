# Contact function for the sales site

A Firebase Cloud Function (2nd gen, Node 22) that receives the form on [../site/](https://github.com/YANG-DB/yang-db/tree/main/site),
validates it again on the server, and saves it as a lead in Firestore. Behind Firebase Hosting, `/api/contact` is
rewritten to it, so the page posts to its own origin (no CORS) and `site/config.js` has `formEndpoint: "/api/contact"`.

| File | What it is |
|---|---|
| `lib.js` | Validation and the lead record. The allowed choices mirror the form; a test fails if they drift apart |
| `handler.js` | The request handler: POST only, size limit, spam trap, 5 requests an hour per address, then store |
| `index.js` | Wires the handler to Firestore (the only file that imports Firebase) |
| `firestore.rules` | Denies every browser read and write; only the function (Admin SDK) touches the data |
| `contact.test.js` | `cd site-functions && npm test` (Node's own test runner; needs no install) |

## What it does with a submission

- Wrong method: 405. Body over about 20 KB: 413. Invalid or missing fields, or no consent: 400 with the list of problems.
- A filled hidden field (`website`) is treated as a bot: it answers `200` and stores nothing.
- More than 5 requests an hour from one address: 429. The address is never stored, only a salted hash of it.
- Valid: one document in `leads`, and, if `LEADS_TO_EMAIL` is set, one in `mail` (read by the Firebase extension
  "Trigger Email from Firestore", if you install it; otherwise read the leads in the Firestore console).
- A failure to save answers 500 and logs the error message only, never the lead.

## Deploy (once)

1. Create a Firebase project and put it on the **Blaze** plan (Cloud Functions need it; a few leads cost close to nothing).
2. `npm install -g firebase-tools`, `firebase login`, then from the repository root `firebase use --add`.
   The repository root's `firebase.json` and `.firebaserc` are **git-ignored on purpose**: they are local deploy
   settings. `firebase.json` needs: hosting `public` = `site`, a rewrite of `/api/contact` to the function `contact`
   (region `us-central1`), functions source `site-functions` (Node 22), and the Firestore rules path
   `site-functions/firestore.rules`.
3. `cd site-functions && npm install`.
4. Create `site-functions/.env.<your-project-id>` (also git-ignored) with:
   ```
   LEADS_TO_EMAIL=you@yourdomain.example
   IP_SALT=<a long random string>
   ```
5. From the repository root: `firebase deploy --only firestore:rules,functions,hosting`.
6. In the Firebase console: connect your custom domain under Hosting; add a TTL policy on collection group `rate`,
   field `expiresAt`, so the counters delete themselves; optionally install "Trigger Email from Firestore" (collection `mail`).
7. Try it: `curl -X POST https://<your-domain>/api/contact -H 'Content-Type: application/json' -d '{}'` should answer 400.

## Not verified

The function has not been deployed, and has not run in the Firebase emulator: the tests cover the logic with a fake
store, and the security headers in `firebase.json` were checked in a browser against a local server, not on Hosting.
The package versions in `package.json` are ranges: run `npm install` and `npm test` after installing. Bot protection is a
spam trap and a per-address limit only; add a CAPTCHA (for example App Check or Turnstile) if spam appears.
