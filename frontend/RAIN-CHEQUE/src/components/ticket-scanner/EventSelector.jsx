import React from 'react';

/** Events the current admin may scan (from GET /admin/scanner/events). */
function EventSelector({ events, value, onChange, disabled }) {
  return (
    <div className="w-full sm:max-w-md">
      <label htmlFor="scanner-event" className="mx-label">Event</label>
      <select
        id="scanner-event"
        value={value ?? ''}
        onChange={(e) => onChange(e.target.value)}
        disabled={disabled}
        className="mx-select"
      >
        <option value="">Choose an event…</option>
        {events.map((event) => (
          <option key={event.id} value={String(event.id)}>
            {event.title}
            {event.startTime ? ` (${new Date(event.startTime).toLocaleDateString()})` : ''}
          </option>
        ))}
      </select>
    </div>
  );
}

export default EventSelector;
