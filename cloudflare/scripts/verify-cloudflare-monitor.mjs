import assert from 'node:assert/strict';
import worker from '../src/index.js';

const adminToken = 'admin-session-token-that-is-long-enough-to-pass-validation';
const memberToken = 'member-session-token-that-is-long-enough-to-pass-validation';
const nowSeconds = Math.floor(Date.now() / 1000);
const analyticsCalls = [];
let analyticsResponse = null;
const analyticsFixture = {
  data: {
    viewer: {
      accounts: [{
        d1AnalyticsAdaptiveGroups: [
          { sum: { readQueries: 7, writeQueries: 3, rowsRead: 100, rowsWritten: 20, queryBatchResponseBytes: 2048 }, quantiles: { queryBatchTimeMsP90: 15 } },
          { sum: { readQueries: 2, writeQueries: 1, rowsRead: 50, rowsWritten: 5, queryBatchResponseBytes: 512 }, quantiles: { queryBatchTimeMsP90: 8 } }
        ],
        workersInvocationsAdaptive: [
          { sum: { requests: 6, errors: 1, subrequests: 4 }, quantiles: { cpuTimeP99: 8 } },
          { sum: { requests: 4, errors: 0, subrequests: 2 }, quantiles: { cpuTimeP99: 12 } }
        ]
      }]
    },
    errors: null
  }
};

const env = {
  MIGRATION_API_ENABLED: 'true',
  ALLOWED_ORIGINS: 'https://bhavishya369.github.io',
  CLOUDFLARE_ANALYTICS_TOKEN: 'analytics-secret-for-test',
  CLOUDFLARE_ACCOUNT_ID: 'test-account',
  CLOUDFLARE_D1_DATABASE_ID: 'test-database',
  CLOUDFLARE_WORKER_SCRIPT_NAME: 'bhavishya-messenger-api',
  DB: {
    prepare(sql) {
      return {
        bind(tokenHash) {
          return {
            async first() {
              if (!sql.includes('FROM worker_sessions')) return null;
              if (tokenHash === adminTokenHash) return { claims_json: JSON.stringify({ messenger: true, admin: true }), last_seen_at: nowSeconds };
              if (tokenHash === memberTokenHash) return { claims_json: JSON.stringify({ messenger: true, admin: false }), last_seen_at: nowSeconds };
              return null;
            },
            async run() { return { meta: { changes: 0 } }; }
          };
        }
      };
    }
  }
};

const { createHash } = await import('node:crypto');
const adminTokenHash = createHash('sha256').update(adminToken).digest('hex');
const memberTokenHash = createHash('sha256').update(memberToken).digest('hex');

globalThis.fetch = async (url, options) => {
  assert.equal(String(url), 'https://api.cloudflare.com/client/v4/graphql');
  assert.equal(options.headers.Authorization, 'Bearer analytics-secret-for-test');
  analyticsCalls.push(JSON.parse(options.body));
  return analyticsResponse || Response.json(analyticsFixture);
};

async function call(token, requestEnv = env) {
  const headers = { Origin: 'https://bhavishya369.github.io' };
  if (token) headers.Authorization = `Bearer ${token}`;
  return worker.fetch(new Request('https://worker.invalid/admin/cloudflare-monitor', { headers }), requestEnv);
}

const denied = await call('');
assert.equal(denied.status, 401, 'reject requests without a Messenger session');

const memberDenied = await call(memberToken);
assert.equal(memberDenied.status, 403, 'deny monitor access to non-admin Messenger sessions');

const missingTokenEnv = { ...env, CLOUDFLARE_ANALYTICS_TOKEN: '' };
const notConfigured = await call(adminToken, missingTokenEnv);
assert.equal(notConfigured.status, 503, 'report missing analytics configuration explicitly');
assert.equal(analyticsCalls.length, 0, 'do not call Cloudflare analytics without a configured secret');

const response = await call(adminToken);
assert.equal(response.status, 200);
assert.equal(response.headers.get('Access-Control-Allow-Origin'), 'https://bhavishya369.github.io');
const result = await response.json();
assert.deepEqual(result.d1, {
  readQueries: 9,
  writeQueries: 4,
  rowsRead: 150,
  rowsWritten: 25,
  queryBatchTimeP90Ms: 15,
  queryBatchResponseBytes: 2560
});
assert.deepEqual(result.worker, {
  requests: 10,
  errors: 1,
  subrequests: 6,
  cpuTimeP99Ms: 12
});
assert.equal(analyticsCalls.length, 1);
assert.match(analyticsCalls[0].query, /quantiles\s*\{\s*queryBatchTimeMsP90\s*\}/);
assert.doesNotMatch(analyticsCalls[0].query, /sum\s*\{[^}]*queryBatchTimeMs/);
assert.equal(analyticsCalls[0].variables.databaseId, 'test-database');
assert.equal(analyticsCalls[0].variables.scriptName, 'bhavishya-messenger-api');

analyticsResponse = Response.json({ errors: [{ message: 'permission denied\nAuthorization: Bearer should-not-leak' }] });
const graphQlError = await call(adminToken);
assert.equal(graphQlError.status, 502);
const graphQlErrorBody = await graphQlError.json();
assert.match(graphQlErrorBody.error, /permission denied/);
assert.doesNotMatch(graphQlErrorBody.error, /should-not-leak/);

analyticsResponse = Response.json({ errors: [{ extensions: { code: 'FORBIDDEN' } }] });
const graphQlErrorWithoutMessage = await call(adminToken);
assert.equal(graphQlErrorWithoutMessage.status, 502);
assert.match((await graphQlErrorWithoutMessage.json()).error, /Account > Account Analytics > Read/,
  'give an actionable permission hint when Cloudflare omits a GraphQL error message');

console.log('Cloudflare monitor verification passed.');
