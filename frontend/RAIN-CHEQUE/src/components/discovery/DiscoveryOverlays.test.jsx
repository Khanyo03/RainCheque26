import React from 'react';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { vi } from 'vitest';
import {
  errorText,
  ERROR_MESSAGES,
  LoadingBadge,
  EmptyState,
  ZoomInMessage,
  ErrorPanel,
} from './DiscoveryOverlays';

describe('errorText', () => {
  it('maps each known kind', () => {
    expect(errorText({ kind: 'network' })).toBe(ERROR_MESSAGES.network);
    expect(errorText({ kind: 'server' })).toBe(ERROR_MESSAGES.server);
    expect(errorText({ kind: 'validation', message: 'Bad bounds' })).toBe('Bad bounds');
    expect(errorText({ kind: 'validation' })).toBe('Invalid request');
  });

  it('falls back to the server message for unknown kinds and missing errors', () => {
    expect(errorText({ kind: 'notFound' })).toBe(ERROR_MESSAGES.server);
    expect(errorText({ kind: 'mystery' })).toBe(ERROR_MESSAGES.server);
    expect(errorText(null)).toBe(ERROR_MESSAGES.server);
    expect(errorText(undefined)).toBe(ERROR_MESSAGES.server);
  });
});

describe('DiscoveryOverlays', () => {
  it('LoadingBadge shows a polite status', () => {
    render(<LoadingBadge />);
    expect(screen.getByRole('status')).toHaveTextContent('Loading events');
  });

  it('EmptyState without filters shows the hint and no clear button', () => {
    render(<EmptyState filtersActive={false} onClearFilters={() => {}} />);
    expect(screen.getByText('No events in this area')).toBeInTheDocument();
    expect(screen.getByText(/zooming out/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /clear filters/i })).not.toBeInTheDocument();
  });

  it('EmptyState with filters offers a working clear button', async () => {
    const onClearFilters = vi.fn();
    render(<EmptyState filtersActive onClearFilters={onClearFilters} />);
    expect(screen.getByText(/no events match your filters/i)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /clear filters/i }));
    expect(onClearFilters).toHaveBeenCalledTimes(1);
  });

  it('ZoomInMessage tells the user to zoom in', () => {
    render(<ZoomInMessage />);
    expect(screen.getByRole('status')).toHaveTextContent('Zoom in to see events');
  });

  it('ErrorPanel shows the mapped message and retries', async () => {
    const onRetry = vi.fn();
    render(<ErrorPanel error={{ kind: 'network' }} onRetry={onRetry} />);
    expect(screen.getByRole('alert')).toHaveTextContent(ERROR_MESSAGES.network);
    await userEvent.click(screen.getByRole('button', { name: /retry/i }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });
});
