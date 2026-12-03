import React from 'react';
import { EMPTY_FILTERS, hasActiveFilters, isInvalidRange } from '../../utils/discoveryFilters';

// Controlled category + date range filters for the discovery map.
// value: { category, fromDate, toDate } where dates are "YYYY-MM-DD" strings.
const DiscoveryFilters = ({
  value = EMPTY_FILTERS,
  onChange,
  onClear,
  categories = [],
  categoriesLoading = false,
  categoriesError = false,
}) => {
  const current = { ...EMPTY_FILTERS, ...value };
  const invalidRange = isInvalidRange(current);
  const active = hasActiveFilters(current);

  const update = (key) => (e) => {
    if (onChange) onChange({ ...current, [key]: e.target.value });
  };

  return (
    <div data-testid="discovery-filter-controls" className="flex flex-col gap-4">
      <div>
        <label htmlFor="discovery-category" className="mx-label">Category</label>
        <select
          id="discovery-category"
          value={current.category}
          onChange={update('category')}
          className="mx-select"
        >
          <option value="">All categories</option>
          {categories.map((cat) => (
            <option key={cat} value={cat}>{cat}</option>
          ))}
        </select>
        {categoriesLoading && <p className="mt-1 text-xs text-gray-700">Loading categories...</p>}
        {categoriesError && (
          <p className="mt-1 text-xs text-gray-700">Couldn&apos;t load categories. Showing all events.</p>
        )}
      </div>
      <div>
        <label htmlFor="discovery-from" className="mx-label">From</label>
        <input
          id="discovery-from"
          type="date"
          value={current.fromDate}
          max={current.toDate || undefined}
          onChange={update('fromDate')}
          aria-invalid={invalidRange || undefined}
          aria-describedby={invalidRange ? 'discovery-date-error' : undefined}
          className="mx-select"
        />
      </div>
      <div>
        <label htmlFor="discovery-to" className="mx-label">To</label>
        <input
          id="discovery-to"
          type="date"
          value={current.toDate}
          min={current.fromDate || undefined}
          onChange={update('toDate')}
          aria-invalid={invalidRange || undefined}
          aria-describedby={invalidRange ? 'discovery-date-error' : undefined}
          className="mx-select"
        />
      </div>
      {invalidRange && (
        <p id="discovery-date-error" role="alert" className="text-sm font-bold text-red-700">
          &apos;From&apos; must be on or before &apos;To&apos;
        </p>
      )}
      <button
        type="button"
        onClick={onClear}
        disabled={!active}
        className="self-start border-4 border-black bg-white px-3 py-1 font-display uppercase tracking-widest text-xs text-black shadow-brutal-sm transition-transform duration-100 hover:-translate-y-[2px] active:translate-y-[2px] active:shadow-none disabled:cursor-not-allowed disabled:opacity-50 disabled:hover:translate-y-0"
      >
        Clear filters
      </button>
    </div>
  );
};

export default DiscoveryFilters;
