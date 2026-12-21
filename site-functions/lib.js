// Pure helpers for the contact form: validation and the lead record. No Firebase imports, so it runs in plain
// `node --test`. The allowed values mirror the form in ../site/index.html: change both together.
'use strict';

const SETUPS = ['Amazon OpenSearch Service', 'Self-managed', 'Other managed service', 'Serverless', 'Not using OpenSearch yet'];
const INTERESTS = ['demo', 'design-partner', 'partner', 'follow'];
const SIZES = ['', 'Under 1 GB', '1 GB to 100 GB', '100 GB to 1 TB', 'Over 1 TB'];
const USECASES = ['retrieval', 'operational', 'observability', 'financial', 'commerce', 'other'];
const MAX = { name: 120, email: 254, company: 200, role: 200, agent: 200, message: 4000, page: 300 };
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function text(value) {
  return typeof value === 'string' ? value.trim() : '';
}

// Returns { spam: true } when the hidden trap field is filled, { errors: [...] } when invalid, or { lead } when valid.
function validateLead(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) return { errors: ['body must be a JSON object'] };
  if (text(body.website)) return { spam: true };

  const errors = [];
  const lead = {};
  for (const key of ['name', 'email', 'company', 'role']) {
    lead[key] = text(body[key]);
    if (!lead[key]) errors.push(`${key} is required`);
  }
  for (const key of ['name', 'email', 'company', 'role', 'agent', 'message', 'page']) {
    if (text(body[key]).length > MAX[key]) errors.push(`${key} is too long`);
  }
  if (lead.email && !EMAIL.test(lead.email)) errors.push('email is not valid');

  lead.setup = text(body.setup);
  if (!SETUPS.includes(lead.setup)) errors.push('setup is not one of the choices');
  lead.interest = text(body.interest);
  if (!INTERESTS.includes(lead.interest)) errors.push('interest is not one of the choices');
  lead.size = text(body.size);
  if (!SIZES.includes(lead.size)) errors.push('size is not one of the choices');

  const raw = body.usecase === undefined ? [] : [].concat(body.usecase);
  lead.usecase = raw.map(text).filter(Boolean);
  if (lead.usecase.some((u) => !USECASES.includes(u))) errors.push('usecase has an unknown choice');

  lead.agent = text(body.agent);
  lead.message = text(body.message);
  lead.page = text(body.page);
  if (!body.consent) errors.push('consent is required');

  return errors.length ? { errors } : { lead };
}

function mailFor(lead, to) {
  const lines = [
    `Name: ${lead.name}`, `Email: ${lead.email}`, `Company: ${lead.company}`, `Role: ${lead.role}`,
    `Interest: ${lead.interest}`, `OpenSearch: ${lead.setup}`, `Data size: ${lead.size || 'not given'}`,
    `Use cases: ${lead.usecase.join(', ') || 'none chosen'}`, `Agent framework: ${lead.agent || 'not given'}`,
    '', lead.message || '(no message)',
  ];
  return { to, message: { subject: `YANG-DB site: ${lead.interest} from ${lead.company}`, text: lines.join('\n') } };
}

module.exports = { validateLead, mailFor, SETUPS, INTERESTS, SIZES, USECASES };
