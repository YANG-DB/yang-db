# Sales site (static)

The public sales and product site for YANG-DB: graph queries and evidence paths over OpenSearch, for AI agents.
Plain HTML, CSS and a little JavaScript: no build step, no dependencies. The copy comes from
[../docs/sales/site-content.md](../docs/sales/site-content.md); change the claims there first, with their source.

| File | What it is |
|---|---|
| `index.html` | The home page: hero, problem, what it does, how it works, use cases, proof, comparison, design partners, partners, form, FAQ |
| `use-cases/*.html`, `design-partners.html`, `page.js` | One page per use case and the design-partner page. Written to the status in `docs/sales/site-content.md`; shared footer script `page.js`. The form preselects from `?interest=` and `?usecase=` |
| `styles.css` | Styles. Same colour and type tokens as `docs/index.html`; follows the visitor's light or dark setting |
| `app.js` | The form (posts JSON to `formEndpoint`), the Serverless note, the footer contact line |
| `config.js` | **The settings to fill in before publishing:** `formEndpoint`, `contactEmail`, `origin` |
| `llms.txt` | A plain-text summary for AI agents, with the "not yet" list. Keep it in step with the page |

## Preview

    cd site && python3 -m http.server 8000     # then open http://localhost:8000

## Before publishing

- The form posts to `/api/contact`, which on **Firebase Hosting** is rewritten to the contact function in
  [site-functions/](https://github.com/YANG-DB/yang-db/blob/main/site-functions/README.md) (steps to deploy are there). On another host, set `formEndpoint`
  in `config.js` to a form service's URL, or to `""`: the form then says it isn't connected and sends nothing.
- Set `contactEmail`, (the privacy notice is `privacy.html`, linked from the form and footer; the owner must confirm the 24-month retention and who the responsible party is).
- Host it on its own domain, on **Firebase Hosting** (decided 2026-12-21): the project site (`docs/`) already uses this
  repository's GitHub Pages, which takes one custom domain. The deploy settings (`firebase.json`, `.firebaserc`) are
  git-ignored and live at the repository root; connect the domain in the Firebase console.
- Add analytics only if wanted (a privacy-friendly one), and add `<link rel="canonical">` and the open-graph URL once
  the domain is known.

## Not done yet

Subpages (one per use case, a design-partner page, a partners page), a screenshot or short video of a real query, a
customer logo or quote (none exist), and the privacy notice.
