import { verifyWorkerSession } from './sessions.js';

const GRAPHQL_ENDPOINT = 'https://api.cloudflare.com/client/v4/graphql';

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }
  });
}

function bearer(request) {
  const authorization = request.headers.get('Authorization') || '';
  return authorization.startsWith('Bearer ') ? authorization.slice(7) : '';
}

function sumMetric(groups, metric) {
  return groups.reduce((total, group) => {
    const value = Number(group?.sum?.[metric] || 0);
    return total + (Number.isFinite(value) ? value : 0);
  }, 0);
}

function safeAnalyticsError(value) {
  return String(value || '')
    .replace(/[\r\n\t]+/g, ' ')
    .replace(/Bearer\s+\S+/gi, 'Bearer [redacted]')
    .slice(0, 240);
}

export async function handleCloudflareMonitor(request, env) {
  if (request.method !== 'GET') return json({ error: 'Method not allowed.' }, 405);

  let claims;
  try {
    claims = await verifyWorkerSession(bearer(request), env);
  } catch (error) {
    console.error('Cloudflare monitor session verification failed:', error);
    return json({ error: 'Unable to verify your admin session right now. Try again shortly.' }, 503);
  }
  if (!claims?.messenger) return json({ error: 'Sign in again to continue.' }, 401);
  if (claims.admin !== true) return json({ error: 'Only an authenticated admin can view Cloudflare analytics.' }, 403);

  if (!env.CLOUDFLARE_ANALYTICS_TOKEN) {
    return json({ error: 'Cloudflare analytics are not configured. Add the CLOUDFLARE_ANALYTICS_TOKEN secret with Account Analytics Read permission.' }, 503);
  }
  if (!env.CLOUDFLARE_ACCOUNT_ID || !env.CLOUDFLARE_D1_DATABASE_ID || !env.CLOUDFLARE_WORKER_SCRIPT_NAME) {
    return json({ error: 'Cloudflare monitor account, database, or Worker identifiers are not configured.' }, 503);
  }

  const now = new Date();
  const dayStart = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()));
  const date = dayStart.toISOString().slice(0, 10);
  const query = `query CloudflareMessengerUsage(
    $accountTag: string!
    $databaseId: string!
    $scriptName: string!
    $date: Date!
    $start: string!
    $end: string!
  ) {
    viewer {
      accounts(filter: { accountTag: $accountTag }) {
        d1AnalyticsAdaptiveGroups(
          limit: 10000
          filter: { databaseId: $databaseId, date_geq: $date, date_leq: $date }
        ) {
          sum { readQueries writeQueries rowsRead rowsWritten queryBatchResponseBytes }
          quantiles { queryBatchTimeMsP90 }
        }
        workersInvocationsAdaptive(
          limit: 10000
          filter: { scriptName: $scriptName, datetime_geq: $start, datetime_leq: $end }
        ) {
          sum { requests errors subrequests }
          quantiles { cpuTimeP99 }
        }
      }
    }
  }`;

  let response;
  try {
    response = await fetch(GRAPHQL_ENDPOINT, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${env.CLOUDFLARE_ANALYTICS_TOKEN}`,
        Accept: 'application/json',
        'Content-Type': 'application/json'
      },
      body: JSON.stringify({
        query,
        variables: {
          accountTag: env.CLOUDFLARE_ACCOUNT_ID,
          databaseId: env.CLOUDFLARE_D1_DATABASE_ID,
          scriptName: env.CLOUDFLARE_WORKER_SCRIPT_NAME,
          date,
          start: dayStart.toISOString(),
          end: now.toISOString()
        }
      }),
      signal: AbortSignal.timeout(10_000)
    });
  } catch (error) {
    console.error('Cloudflare analytics request failed:', error);
    return json({ error: 'Cloudflare analytics could not be reached. Try again shortly.' }, 502);
  }

  if (!response.ok) {
    let detail = '';
    try {
      const errorBody = await response.clone().json();
      detail = safeAnalyticsError(errorBody.errors?.[0]?.message || errorBody.messages?.[0]?.message);
    } catch (error) {
      console.warn('Cloudflare analytics error response was not JSON:', error);
    }
    console.error('Cloudflare analytics returned HTTP status:', response.status, detail);
    return json({
      error: detail
        ? `Cloudflare analytics returned ${response.status}: ${detail}`
        : 'Cloudflare analytics could not be loaded. Check the Account Analytics Read token permissions.'
    }, 502);
  }

  let result;
  try {
    result = await response.json();
  } catch (error) {
    console.error('Cloudflare analytics returned invalid JSON:', error);
    return json({ error: 'Cloudflare analytics returned an unreadable response.' }, 502);
  }
  if (Array.isArray(result.errors) && result.errors.length) {
    const detail = safeAnalyticsError(result.errors.map(error => error.message).filter(Boolean).join('; '));
    console.error('Cloudflare analytics GraphQL query failed:', detail);
    return json({
      error: detail
        ? `Cloudflare analytics query failed: ${detail}`
        : 'Cloudflare rejected the analytics query. Verify the token has Account > Account Analytics > Read access for this account, and confirm the configured account, D1 database, and Worker identifiers.'
    }, 502);
  }

  const account = result.data?.viewer?.accounts?.[0];
  if (!account) return json({ error: 'Cloudflare returned no analytics for the configured account.' }, 502);
  const d1 = account.d1AnalyticsAdaptiveGroups || [];
  const workers = account.workersInvocationsAdaptive || [];

  return json({
    fetchedAt: now.toISOString(),
    dayStartsAt: dayStart.toISOString(),
    worker: {
      requests: sumMetric(workers, 'requests'),
      errors: sumMetric(workers, 'errors'),
      subrequests: sumMetric(workers, 'subrequests'),
      cpuTimeP99Ms: workers.reduce((maximum, group) => Math.max(maximum, Number(group?.quantiles?.cpuTimeP99 || 0)), 0)
    },
    d1: {
      readQueries: sumMetric(d1, 'readQueries'),
      writeQueries: sumMetric(d1, 'writeQueries'),
      rowsRead: sumMetric(d1, 'rowsRead'),
      rowsWritten: sumMetric(d1, 'rowsWritten'),
      queryBatchTimeP90Ms: d1.reduce((maximum, group) =>
        Math.max(maximum, Number(group?.quantiles?.queryBatchTimeMsP90 || 0)), 0),
      queryBatchResponseBytes: sumMetric(d1, 'queryBatchResponseBytes')
    }
  });
}
