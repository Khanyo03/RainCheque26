import { render, screen, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { vi } from 'vitest';
import DiscoveryFilters from './DiscoveryFilters';

const EMPTY = { category: '', fromDate: '', toDate: '' };

describe('DiscoveryFilters', () => {
  let onChange;
  let onClear;

  beforeEach(() => {
    onChange = vi.fn();
    onClear = vi.fn();
  });

  const renderFilters = (props = {}) =>
    render(
      <DiscoveryFilters
        value={EMPTY}
        onChange={onChange}
        onClear={onClear}
        categories={['Music', 'Sports']}
        {...props}
      />
    );

  it('renders "All categories" plus the fetched categories', () => {
    renderFilters();
    const select = screen.getByLabelText('Category');
    const options = Array.from(select.querySelectorAll('option')).map((o) => [o.value, o.textContent]);
    expect(options).toEqual([
      ['', 'All categories'],
      ['Music', 'Music'],
      ['Sports', 'Sports'],
    ]);
  });

  it('calls onChange for each control', async () => {
    renderFilters();
    await userEvent.selectOptions(screen.getByLabelText('Category'), 'Sports');
    expect(onChange).toHaveBeenLastCalledWith({ ...EMPTY, category: 'Sports' });
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2030-12-20' } });
    expect(onChange).toHaveBeenLastCalledWith({ ...EMPTY, fromDate: '2030-12-20' });
    fireEvent.change(screen.getByLabelText('To'), { target: { value: '2030-12-22' } });
    expect(onChange).toHaveBeenLastCalledWith({ ...EMPTY, toDate: '2030-12-22' });
  });

  it('disables Clear filters when nothing is set', () => {
    renderFilters();
    expect(screen.getByRole('button', { name: /clear filters/i })).toBeDisabled();
  });

  it('calls onClear when filters are set', async () => {
    renderFilters({ value: { ...EMPTY, category: 'Music' } });
    const button = screen.getByRole('button', { name: /clear filters/i });
    expect(button).toBeEnabled();
    await userEvent.click(button);
    expect(onClear).toHaveBeenCalledTimes(1);
  });

  it('shows the invalid-range error when from is after to', () => {
    renderFilters({ value: { ...EMPTY, fromDate: '2030-12-23', toDate: '2030-12-22' } });
    expect(screen.getByRole('alert')).toHaveTextContent("'From' must be on or before 'To'");
    expect(screen.getByLabelText('From')).toHaveAttribute('aria-invalid', 'true');
  });

  it('shows no error for a valid range', () => {
    renderFilters({ value: { ...EMPTY, fromDate: '2030-12-20', toDate: '2030-12-22' } });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('keeps the select usable and shows a note when categories fail to load', () => {
    renderFilters({ categories: [], categoriesError: true });
    const select = screen.getByLabelText('Category');
    expect(select).toBeEnabled();
    expect(select.querySelectorAll('option')).toHaveLength(1);
    expect(screen.getByText(/couldn't load categories/i)).toBeInTheDocument();
  });
});
