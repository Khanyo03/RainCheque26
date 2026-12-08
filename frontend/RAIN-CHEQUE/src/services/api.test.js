import { describe, it, expect, afterEach, vi } from 'vitest';
import api, { CORRELATION_HEADER, newCorrelationId } from './api';

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

function runRequestInterceptor(config) {
  return api.interceptors.request.handlers.find(Boolean).fulfilled(config);
}

describe('api correlation ID', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('adds a fresh X-Correlation-Id to every request', () => {
    const a = runRequestInterceptor({ headers: {} });
    const b = runRequestInterceptor({ headers: {} });
    expect(a.headers[CORRELATION_HEADER]).toMatch(UUID_RE);
    expect(b.headers[CORRELATION_HEADER]).toMatch(UUID_RE);
    expect(a.headers[CORRELATION_HEADER]).not.toBe(b.headers[CORRELATION_HEADER]);
  });

  it('falls back when crypto.randomUUID is unavailable', () => {
    vi.stubGlobal('crypto', {});
    expect(newCorrelationId()).toMatch(UUID_RE);
  });
});
