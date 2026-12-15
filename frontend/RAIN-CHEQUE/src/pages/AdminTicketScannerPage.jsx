import React, { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, ShieldOff } from 'lucide-react';
import { adminScannerService } from '../services/api';
import LoadingSpinner from '../components/LoadingSpinner';
import ErrorAlert from '../components/ErrorAlert';
import EventSelector from '../components/ticket-scanner/EventSelector';
import TicketScanner from '../components/ticket-scanner/TicketScanner';
import AttendancePanel from '../components/ticket-scanner/AttendancePanel';

function parseEventId(raw) {
  if (raw === undefined) return null;
  return /^\d+$/.test(raw) ? Number(raw) : NaN;
}

function formatEventDate(iso) {
  if (!iso) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  return date.toLocaleString(undefined, {
    weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit',
  });
}

/**
 * Admin ticket scanner. /admin/scanner shows the event selector only;
 * /admin/events/:id/scanner opens the scanner for one event. Wrapped in AdminRoute;
 * the backend still checks that the admin may manage the event.
 */
function AdminTicketScannerPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const eventId = parseEventId(id);

  const [events, setEvents] = useState([]);
  const [eventsError, setEventsError] = useState(null);
  const [eventsLoading, setEventsLoading] = useState(true);

  const [event, setEvent] = useState(null);
  const [eventState, setEventState] = useState(eventId === null ? 'none' : 'loading');
  const [attendanceToken, setAttendanceToken] = useState(0);

  useEffect(() => {
    let cancelled = false;
    setEventsLoading(true);
    adminScannerService.listEvents({ size: 100 })
      .then((response) => {
        if (!cancelled) {
          setEvents(response.data?.content || []);
          setEventsError(null);
        }
      })
      .catch(() => {
        if (!cancelled) setEventsError('Could not load your events.');
      })
      .finally(() => {
        if (!cancelled) setEventsLoading(false);
      });
    return () => { cancelled = true; };
  }, []);

  useEffect(() => {
    if (eventId === null) {
      setEvent(null);
      setEventState('none');
      return undefined;
    }
    if (Number.isNaN(eventId)) {
      setEvent(null);
      setEventState('notfound');
      return undefined;
    }
    let cancelled = false;
    setEventState('loading');
    adminScannerService.getEvent(eventId)
      .then((response) => {
        if (!cancelled) {
          setEvent(response.data);
          setEventState('ready');
        }
      })
      .catch((err) => {
        if (cancelled) return;
        const status = err?.response?.status;
        setEvent(null);
        setEventState(status === 403 ? 'forbidden' : status === 404 ? 'notfound' : 'error');
      });
    return () => { cancelled = true; };
  }, [eventId]);

  const handleCheckedIn = useCallback(() => setAttendanceToken((t) => t + 1), []);

  const handleSelect = (value) => {
    navigate(value ? `/admin/events/${value}/scanner` : '/admin/scanner');
  };

  return (
    <div className="max-w-6xl mx-auto space-y-6">
      <div className="flex flex-col gap-4 border-4 border-black bg-black p-6 shadow-brutal-red sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h1 className="font-display text-3xl uppercase tracking-tighter text-white md:text-5xl">Ticket Scanner</h1>
          <p className="mt-1 text-sm text-gray-300">Scan customers&apos; ticket QR codes at the entrance.</p>
        </div>
        <Link
          to="/admin/events"
          className="inline-flex shrink-0 items-center gap-2 border-4 border-white bg-black px-4 py-2 font-display text-sm uppercase tracking-tight text-white"
        >
          <ArrowLeft className="h-4 w-4" aria-hidden="true" />
          Event Management
        </Link>
      </div>

      <div className="mx-panel p-5 space-y-4">
        {eventsError && <ErrorAlert message={eventsError} />}
        {eventsLoading ? (
          <p className="text-sm">Loading your events…</p>
        ) : events.length === 0 && !eventsError ? (
          <p className="text-sm font-bold">
            You have no events to scan. Ask an administrator to assign you to an event.
          </p>
        ) : (
          <EventSelector
            events={events}
            value={eventId !== null && !Number.isNaN(eventId) ? String(eventId) : ''}
            onChange={handleSelect}
          />
        )}

        {eventState === 'ready' && event && (
          <div className="border-l-8 border-red-700 pl-4">
            <h2 className="font-display text-2xl uppercase tracking-tight">{event.title}</h2>
            <p className="text-sm text-gray-700">
              {[formatEventDate(event.startTime), event.venueName].filter(Boolean).join(' · ')}
            </p>
            {event.status && event.status !== 'PUBLISHED' && (
              <p className="mt-1 text-xs font-bold uppercase tracking-widest">Event status: {event.status}</p>
            )}
          </div>
        )}
      </div>

      {eventState === 'none' && !eventsLoading && events.length > 0 && (
        <p className="font-bold">Choose an event to start scanning.</p>
      )}
      {eventState === 'loading' && <LoadingSpinner />}
      {eventState === 'forbidden' && (
        <div role="alert" className="flex items-start gap-3 border-4 border-black bg-red-700 p-5 text-white shadow-brutal">
          <ShieldOff className="h-8 w-8 flex-shrink-0" aria-hidden="true" />
          <div>
            <p className="font-display text-xl uppercase tracking-tight">Not authorised</p>
            <p className="text-sm font-bold">You are not assigned to scan tickets for this event.</p>
          </div>
        </div>
      )}
      {eventState === 'notfound' && <ErrorAlert message="Event not found." />}
      {eventState === 'error' && <ErrorAlert message="Could not load this event. Please try again." />}

      {eventState === 'ready' && event && (
        <>
          <TicketScanner key={event.id} eventId={event.id} onCheckedIn={handleCheckedIn} />
          <AttendancePanel key={`attendance-${event.id}`} eventId={event.id} refreshToken={attendanceToken} />
        </>
      )}
    </div>
  );
}

export default AdminTicketScannerPage;
