# Sales site (static)

The public sales and product site for YANG-DB: graph queries and evidence paths over OpenSearch, for AI agents.
Plain HTML, CSS and a little JavaScript: no build step, no dependencies. The copy comes from
[../docs/sales/site-content.md](../docs/sales/site-content.md); change the claims there first, with their source.

| File | What it is |
|---|---|
| `index.html` | The home page: hero, problem, what it does, how it works, use cases, proof, comparison, design partners, partners, form, FAQ |
| `styles.css` | Styles. Same colour and type tokens as `docs/index.html`; follows the visitor's light or dark setting |
| `app.js` | The form (posts JSON to `formEndpoint`), the Serverless note, the footer contact line |
| `config.js` | **The settings to fill in before publishing:** `formEndpoint`, `contactEmail`, `origin` |
| `llms.txt` | A plain-text summary for AI agents, with the "not yet" list. Keep it in step with the page |

## Preview

    cd site && python3 -m http.server 8000     # then open http://localhost:8000

## Before publishing

- Set `formEndpoint` in `config.js`. Until then the form sends nothing and says so. Any endpoint that accepts a JSON
  POST works (a form service, or API Gateway and a Lambda that writes to SES or a table).
- Set `contactEmail`, and add a privacy notice link next to the consent line (not written yet).
- Host it on its own domain: the project site (`docs/`) already uses this repository's GitHub Pages, and a Pages site
  takes one custom domain. Put `site/` in its own repository (or a static host such as Cloudflare Pages or S3 and
  CloudFront) and point the domain at it.
- Add analytics only if wanted (a privacy-friendly one), and add `<link rel="canonical">` and the open-graph URL once
  the domain is known.

## Not done yet

Subpages (one per use case, a design-partner page, a partners page), a screenshot or short video of a real query, a
customer logo or quote (none exist), and the privacy notice.
