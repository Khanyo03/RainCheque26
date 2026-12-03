import React, { useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { format } from 'date-fns';
import { Calendar, MapPin, X } from 'lucide-react';

// Same date-fns patterns as EventDetailPage; new Date(iso) renders in the
// user's local time zone.
export function formatStart(startTime) {
  if (!startTime) return null;
  const date = new Date(startTime);
  if (Number.isNaN(date.getTime())) return null;
  return `${format(date, 'MMM dd, yyyy')} · ${format(date, 'hh:mm a')}`;
}

// EventDetailPage prints tier prices as `R{price}` (ZAR). minPrice has no currency field.
export function formatMinPrice(minPrice) {
  if (minPrice === null || minPrice === undefined || minPrice === '') return null;
  if (!Number.isFinite(Number(minPrice))) return null;
  return `From R${minPrice}`;
}

const EventInfoCard = ({ item, onClose }) => {
  const cardRef = useRef(null);

  // Escape dismisses the card; focus moves to it so keyboard users land on it.
  useEffect(() => {
    const onKeyDown = (e) => {
      if (e.key === 'Escape' && onClose) onClose();
    };
    document.addEventListener('keydown', onKeyDown);
    return () => document.removeEventListener('keydown', onKeyDown);
  }, [onClose]);

  useEffect(() => {
    if (cardRef.current) cardRef.current.focus();
  }, [item?.id]);

  if (!item) return null;

  const start = formatStart(item.startTime);
  const price = formatMinPrice(item.minPrice);
  const to = item.detailsPath || `/events/${item.id}`;

  return (
    <div
      ref={cardRef}
      tabIndex={-1}
      role="dialog"
      aria-label={`Event details: ${item.title ?? 'Event'}`}
      data-testid="event-info-card"
      className="border-4 border-black bg-white p-4 shadow-brutal focus:outline-none"
    >
      <div className="flex items-start justify-between gap-3">
        <h3 className="font-display uppercase tracking-tight text-lg leading-tight">{item.title}</h3>
        <button
          type="button"
          onClick={onClose}
          aria-label="Close event card"
          className="shrink-0 border-4 border-black bg-white p-1 hover:bg-red-700 hover:text-white"
        >
          <X className="w-4 h-4" aria-hidden="true" />
        </button>
      </div>

      {item.category && (
        <span className="mt-2 inline-block border-2 border-black bg-red-700 px-2 py-0.5 font-display uppercase tracking-widest text-[11px] text-white">
          {item.category}
        </span>
      )}

      <div className="mt-3 space-y-1 text-sm font-bold">
        {item.venueName && (
          <p className="flex items-center gap-2">
            <MapPin className="w-4 h-4 text-red-700" aria-hidden="true" />
            <span>{item.venueName}</span>
          </p>
        )}
        {start && (
          <p className="flex items-center gap-2">
            <Calendar className="w-4 h-4 text-red-700" aria-hidden="true" />
            <span>{start}</span>
          </p>
        )}
        {price && <p className="font-display text-base">{price}</p>}
      </div>

      <Link
        to={to}
        className="mt-4 inline-flex items-center justify-center border-4 border-black bg-red-700 px-4 py-2 font-display uppercase tracking-tight text-sm text-white shadow-brutal-sm transition-transform duration-100 hover:-translate-x-[2px] hover:-translate-y-[2px] active:translate-x-[3px] active:translate-y-[3px] active:shadow-none"
      >
        View event
      </Link>
    </div>
  );
};

export default EventInfoCard;
