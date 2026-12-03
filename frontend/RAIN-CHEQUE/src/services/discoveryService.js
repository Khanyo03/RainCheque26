import axios from 'axios';
import api from './api';

const isEmpty = (v) => v === undefined || v === null || (typeof v === 'string' && v.trim() === '');

const toIso = (v) => (v instanceof Date ? v.toISOString() : v);

// Drops null/undefined/empty values and normalises Date values to ISO strings.
export function buildParams(input = {}) {
  const params = {};
  for (const [key, value] of Object.entries(input)) {
    if (isEmpty(value)) continue;
    params[key] = key === 'from' || key === 'to' ? toIso(value) : value;
  }
  return params;
}

export async function searchEventsInBounds(
  { north, south, east, west, from, to, category, limit } = {},
  { signal } = {}
) {
  const response = await api.get('/discovery/events', {
    params: buildParams({ north, south, east, west, from, to, category, limit }),
    signal,
  });
  return response.data;
}

export async function searchEventsNearby(
  { latitude, longitude, radiusMeters, from, to, category, limit } = {},
  { signal } = {}
) {
  const response = await api.get('/discovery/events/nearby', {
    params: buildParams({ latitude, longitude, radiusMeters, from, to, category, limit }),
    signal,
  });
  return response.data;
}

export async function getDiscoveryEvent(id, { signal } = {}) {
  const response = await api.get(`/discovery/events/${encodeURIComponent(id)}`, { signal });
  return response.data;
}

export const isAbortError = (err) =>
  axios.isCancel(err) || err?.name === 'CanceledError' || err?.name === 'AbortError';

// Maps an axios error to { kind, message, fieldErrors }.
export function toDiscoveryError(err) {
  if (isAbortError(err)) {
    return { kind: 'aborted', message: 'Request cancelled', fieldErrors: [] };
  }
  const status = err?.response?.status;
  const data = err?.response?.data;
  if (!err?.response) {
    return { kind: 'network', message: 'Could not reach the server. Check your connection.', fieldErrors: [] };
  }
  const message = (data && data.message) || '';
  const fieldErrors = Array.isArray(data?.fieldErrors) ? data.fieldErrors : [];
  if (status === 400) {
    return { kind: 'validation', message: message || 'Invalid request', fieldErrors };
  }
  if (status === 404) {
    return { kind: 'notFound', message: message || 'Event not found', fieldErrors: [] };
  }
  return { kind: 'server', message: message || 'Something went wrong. Please try again.', fieldErrors: [] };
}
