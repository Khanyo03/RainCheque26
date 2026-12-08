// Public tier availability (privacy review F-3): the API sends a status, not stock counts.
export const AVAILABILITY_LABELS = {
  AVAILABLE: 'Available',
  FEW_LEFT: 'Few left',
  SOLD_OUT: 'Sold out',
};

const STYLES = {
  AVAILABLE: 'bg-white text-black',
  FEW_LEFT: 'bg-yellow-300 text-black',
  SOLD_OUT: 'bg-black text-white',
};

export const isSoldOut = (tier) => tier?.availability === 'SOLD_OUT';

export default function AvailabilityBadge({ availability }) {
  const label = AVAILABILITY_LABELS[availability];
  if (!label) return null;
  return (
    <span
      data-testid="availability-badge"
      data-availability={availability}
      className={`inline-block border-2 border-black px-2 py-0.5 font-display text-[10px] uppercase tracking-widest ${STYLES[availability]}`}
    >
      {label}
    </span>
  );
}
