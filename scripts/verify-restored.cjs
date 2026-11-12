// Smoke check for an isolated restored database through a running server.
// CHECK_BASE_URL, CHECK_LOGIN and CHECK_PASSWORD are read only from the environment.
const assert = require('node:assert/strict');
const base = process.env.CHECK_BASE_URL || 'http://127.0.0.1:18081';
let cookie = '', token = '';
async function request(path, method = 'GET', body) {
  const response = await fetch(base + '/api/v1' + path, {
    method,
    headers: { 'Content-Type': 'application/json', Cookie: cookie, ...(method !== 'GET' ? { 'X-CSRF-TOKEN': token } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(20000),
  });
  const set = response.headers.get('set-cookie');
  if (set) cookie = set.split(';')[0];
  assert.equal(response.status, 200, method + ' ' + path + ' failed');
  return response.json();
}
(async () => {
  assert.ok(process.env.CHECK_LOGIN && process.env.CHECK_PASSWORD, 'Set CHECK_LOGIN and CHECK_PASSWORD for a synthetic test account');
  token = (await request('/auth/csrf')).csrfToken;
  await request('/auth/login', 'POST', { login: process.env.CHECK_LOGIN, password: process.env.CHECK_PASSWORD });
  token = (await request('/auth/csrf')).csrfToken;
  const profile = await request('/me');
  assert.equal(profile.onboardingCompleted, true);
  const plans = await request('/meal-plans');
  assert.ok(plans.items.length > 0, 'Restored account must have an existing plan');
  const plan = await request('/meal-plans/' + plans.items[0].id);
  assert.equal(plan.items.length, plan.plan.daysCount * 4);
  const shopping = await request('/meal-plans/' + plan.plan.id + '/shopping-list');
  assert.equal(shopping.totalCost, plan.totals.cost);
  assert.ok(shopping.items.length > 0);
  console.log('Restore smoke passed: login, profile, historical menu, snapshots and shopping totals.');
})().catch(error => { console.error(error.message); process.exitCode = 1; });
