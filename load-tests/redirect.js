import http from 'k6/http';
import { check } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const redirectLatency = new Trend('redirect_latency_ms', true);
const redirectFailures = new Rate('redirect_failures');

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const TARGET_URL = __ENV.TARGET_URL || 'https://example.com/load-test-target';

export const options = {
    stages: [
        { duration: '15s', target: 100 },
        { duration: '30s', target: 500 },
        { duration: '30s', target: 500 },
        { duration: '15s', target: 0 },
    ],
    thresholds: {
        http_req_duration: ['p(95)<50', 'p(99)<120'],
        redirect_latency_ms: ['p(95)<50'],
        redirect_failures: ['rate<0.01'],
        http_req_failed: ['rate<0.01'],
    },
};

export function setup() {
    // Seed a short URL once so virtual users hammer a warm Redis cache entry.
    // Note: if running with default strict per-IP redirect rate limits (100 rps),
    // raise RL_REDIRECT_REPLENISH / RL_REDIRECT_BURST in .env for benchmarking.
    const res = http.post(
        `${BASE_URL}/api/v1/urls`,
        JSON.stringify({ longUrl: TARGET_URL }),
        { headers: { 'Content-Type': 'application/json' } }
    );
    check(res, {
        'setup created short URL (201)': (r) => r.status === 201,
    });
    const body = res.json();
    return { shortCode: body.shortCode };
}

export default function (data) {
    const res = http.get(`${BASE_URL}/${data.shortCode}`, {
        redirects: 0,
        tags: { name: 'GET /:shortCode' },
    });

    const ok = check(res, {
        'status is 302': (r) => r.status === 302,
        'has Location header': (r) => Boolean(r.headers.Location),
    });
    redirectLatency.add(res.timings.duration);
    redirectFailures.add(!ok);
}
