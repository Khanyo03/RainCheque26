import React, { useCallback, useEffect, useRef, useState } from 'react';
import { RefreshCw, Users } from 'lucide-react';
import { adminScannerService } from '../../services/api';

/** Other scanners may be checking people in at the same event, so refresh on a timer too. */
export const ATTENDANCE_REFRESH_MS = 30000;
export const RECENT_CHECK_INS = 10;

function formatTime(iso) {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '—';
  return date.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

function Stat({ label, value }) {
  return (
    <div className="border-4 border-black bg-white p-3 text-center">
      <dd className="font-display text-3xl leading-none text-black">{value}</dd>
      <dt className="mt-1 text-[10px] font-display uppercase tracking-widest text-gray-600">{label}</dt>
    </div>
  );
}

/**
 * Attendance counts and the latest check-ins for one event. Counts come from the backend.
 * Refreshes on mount, whenever refreshToken changes (after a successful scan), every 30 seconds,
 * and on demand.
 */
function AttendancePanel({ eventId, refreshToken = 0 }) {
  const [summary, setSummary] = useState(null);
  const [checkIns, setCheckIns] = useState([]);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const requestRef = useRef(0);

  const load = useCallback(async () => {
    const requestId = ++requestRef.current;
    setLoading(true);
    try {
      const [summaryResponse, checkInsResponse] = await Promise.all([
        adminScannerService.getSummary(eventId),
        adminScannerService.listCheckIns(eventId, { page: 0, size: RECENT_CHECK_INS }),
      ]);
      if (requestId !== requestRef.current) return;
      setSummary(summaryResponse.data);
      setCheckIns(checkInsResponse.data?.content || []);
      setError(null);
    } catch {
      if (requestId !== requestRef.current) return;
      setError('Could not refresh attendance. The numbers shown may be out of date.');
    } finally {
      if (requestId === requestRef.current) setLoading(false);
    }
  }, [eventId]);

  useEffect(() => {
    load();
  }, [load, refreshToken]);

  useEffect(() => {
    const timer = setInterval(load, ATTENDANCE_REFRESH_MS);
    return () => {
      clearInterval(timer);
      requestRef.current += 1;
    };
  }, [load]);

  const percentage = summary ? Math.min(Math.max(summary.checkInPercentage || 0, 0), 100) : 0;

  return (
    <section aria-labelledby="attendance-heading" className="mx-panel p-5 space-y-4">
      <div className="flex items-center justify-between gap-3">
        <h2 id="attendance-heading" className="flex items-center gap-2 font-display text-xl uppercase tracking-tight">
          <Users className="h-5 w-5" aria-hidden="true" />
          Attendance
        </h2>
        <button
          type="button"
          onClick={load}
          disabled={loading}
          className="inline-flex items-center gap-2 border-2 border-black bg-white px-3 py-1 text-xs font-display uppercase tracking-widest disabled:opacity-50"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
          Refresh
        </button>
      </div>

      {error && (
        <p role="alert" className="border-2 border-black bg-yellow-300 p-2 text-sm font-bold">{error}</p>
      )}

      {summary ? (
        <>
          <dl className="grid grid-cols-3 gap-3" data-testid="attendance-stats">
            <Stat label="Checked in" value={summary.checkedInCount} />
            <Stat label="Not yet in" value={summary.notCheckedInCount} />
            <Stat label="Eligible tickets" value={summary.totalEligibleTickets} />
          </dl>
          <div>
            <div
              role="progressbar"
              aria-label="Checked in"
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={percentage}
              aria-valuetext={`${percentage}% checked in`}
              className="h-4 w-full border-2 border-black bg-white"
            >
              <div className="h-full bg-red-700" style={{ width: `${percentage}%` }} />
            </div>
            <p className="mt-1 text-xs font-bold">{percentage}% checked in</p>
          </div>
        </>
      ) : (
        !error && <p className="text-sm">Loading attendance…</p>
      )}

      <div>
        <h3 className="mb-2 font-display text-sm uppercase tracking-widest">Recent check-ins</h3>
        {checkIns.length === 0 ? (
          <p className="text-sm text-gray-600">No check-ins yet.</p>
        ) : (
          <ul className="divide-y-2 divide-black border-2 border-black" aria-label="Recent check-ins">
            {checkIns.map((c) => (
              <li key={c.ticketReference} className="flex flex-wrap items-baseline justify-between gap-2 p-2 text-sm">
                <span className="font-bold">{c.holderName || 'Unknown holder'}</span>
                <span className="text-gray-700">{[c.ticketType, c.ticketReference].filter(Boolean).join(' · ')}</span>
                <span className="font-mono text-xs">
                  {formatTime(c.checkedInAt)}
                  {c.checkedInBy ? ` by ${c.checkedInBy}` : ''}
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}

export default AttendancePanel;
