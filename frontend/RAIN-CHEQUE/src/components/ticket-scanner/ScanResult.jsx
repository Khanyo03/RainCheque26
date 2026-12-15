import React from 'react';
import { CheckCircle, XCircle, AlertTriangle } from 'lucide-react';

/** Heading and admit decision per backend result code. The text carries the meaning, not the colour. */
const RESULT_COPY = {
  VALID_CHECKED_IN: { title: 'Admit: checked in', admit: true },
  ALREADY_CHECKED_IN: { title: 'Do not admit: already used', admit: false },
  INVALID_TICKET: { title: 'Do not admit: invalid ticket', admit: false },
  WRONG_EVENT: { title: 'Do not admit: wrong event', admit: false },
  CANCELLED: { title: 'Do not admit: cancelled', admit: false },
  REFUNDED: { title: 'Do not admit: refunded', admit: false },
  PAYMENT_NOT_CONFIRMED: { title: 'Do not admit: payment not confirmed', admit: false },
  UNAUTHORISED_EVENT: { title: 'Not authorised for this event', admit: false },
};

function formatTime(iso) {
  if (!iso) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  return date.toLocaleString(undefined, {
    day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', second: '2-digit',
  });
}

function Detail({ label, value }) {
  if (!value) return null;
  return (
    <div>
      <dt className="text-[10px] font-display uppercase tracking-widest opacity-80">{label}</dt>
      <dd className="font-bold break-all">{value}</dd>
    </div>
  );
}

/**
 * Shows the latest scan outcome. The live region is always rendered so screen readers
 * announce each new result.
 *
 * result: null
 *       | { kind: 'response', data: TicketScanResponse }
 *       | { kind: 'error', message: string }
 */
function ScanResult({ result }) {
  let body = (
    <p className="text-sm text-gray-600">Point the camera at a ticket QR code.</p>
  );
  let tone = 'border-black bg-white text-black';

  if (result?.kind === 'error') {
    tone = 'border-black bg-yellow-300 text-black';
    body = (
      <div className="flex items-start gap-3">
        <AlertTriangle className="h-8 w-8 flex-shrink-0" aria-hidden="true" />
        <div>
          <p className="font-display text-xl uppercase tracking-tight">Scan not completed</p>
          <p className="mt-1 text-sm font-bold">{result.message}</p>
        </div>
      </div>
    );
  } else if (result?.kind === 'response') {
    const data = result.data || {};
    const copy = RESULT_COPY[data.result] || { title: 'Do not admit', admit: false };
    const checkedInLabel = data.result === 'ALREADY_CHECKED_IN' ? 'First checked in' : 'Checked in at';
    tone = copy.admit ? 'border-black bg-green-600 text-white' : 'border-black bg-red-700 text-white';
    const Icon = copy.admit ? CheckCircle : XCircle;
    body = (
      <div>
        <div className="flex items-start gap-3">
          <Icon className="h-10 w-10 flex-shrink-0" aria-hidden="true" />
          <div>
            <p className="font-display text-2xl uppercase tracking-tight">{copy.title}</p>
            {data.message && <p className="mt-1 text-sm font-bold">{data.message}</p>}
          </div>
        </div>
        <dl className="mt-4 grid grid-cols-2 gap-3 text-sm">
          <Detail label="Holder" value={data.holderName} />
          <Detail label="Ticket type" value={data.ticketType} />
          <Detail label="Seat" value={data.seatNumber} />
          <Detail label="Reference" value={data.ticketReference} />
          <Detail label={checkedInLabel} value={formatTime(data.checkedInAt)} />
        </dl>
      </div>
    );
  }

  return (
    <section
      aria-label="Scan result"
      role="status"
      aria-live="assertive"
      aria-atomic="true"
      data-testid="scan-result"
      className={`border-4 p-5 shadow-brutal ${tone}`}
    >
      {body}
    </section>
  );
}

export default ScanResult;
