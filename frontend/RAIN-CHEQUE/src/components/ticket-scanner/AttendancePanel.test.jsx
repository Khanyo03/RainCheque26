import React from 'react';
import { render, screen, waitFor, fireEvent, act, within } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';

vi.mock('../../services/api', () => ({
  default: {},
  adminScannerService: {
    getSummary: vi.fn(),
    listCheckIns: vi.fn(),
  },
}));

import AttendancePanel, { ATTENDANCE_REFRESH_MS, RECENT_CHECK_INS } from './AttendancePanel';
import { adminScannerService } from '../../services/api';

const SUMMARY = {
  eventId: 7,
  totalEligibleTickets: 120,
  checkedInCount: 45,
  notCheckedInCount: 75,
  checkInPercentage: 37.5,
};

const CHECK_INS = [
  {
    ticketReference: 'TKT-B',
    ticketType: 'VIP',
    holderName: 'Thandi Mokoena',
    checkedInAt: '2026-12-20T16:31:07Z',
    checkedInBy: 'Door Staff',
  },
  {
    ticketReference: 'TKT-A',
    ticketType: 'General Admission',
    holderName: 'Sipho Dlamini',
    checkedInAt: '2026-12-20T16:30:00Z',
    checkedInBy: 'Door Staff',
  },
];

describe('AttendancePanel', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    adminScannerService.getSummary.mockResolvedValue({ data: SUMMARY });
    adminScannerService.listCheckIns.mockResolvedValue({ data: { content: CHECK_INS } });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('shows backend counts and the checked-in percentage', async () => {
    render(<AttendancePanel eventId={7} />);

    const stats = await screen.findByTestId('attendance-stats');
    expect(within(stats).getByText('45')).toBeInTheDocument();
    expect(within(stats).getByText('75')).toBeInTheDocument();
    expect(within(stats).getByText('120')).toBeInTheDocument();
    expect(screen.getByText('37.5% checked in')).toBeInTheDocument();
    expect(screen.getByRole('progressbar', { name: 'Checked in' })).toHaveAttribute('aria-valuenow', '37.5');

    expect(adminScannerService.getSummary).toHaveBeenCalledWith(7);
    expect(adminScannerService.listCheckIns).toHaveBeenCalledWith(7, { page: 0, size: RECENT_CHECK_INS });
  });

  it('lists recent check-ins with holder, type, reference and admin', async () => {
    render(<AttendancePanel eventId={7} />);

    const list = await screen.findByRole('list', { name: 'Recent check-ins' });
    const items = within(list).getAllByRole('listitem');
    expect(items).toHaveLength(2);
    expect(items[0]).toHaveTextContent('Thandi Mokoena');
    expect(items[0]).toHaveTextContent('VIP · TKT-B');
    expect(items[0]).toHaveTextContent('by Door Staff');
    expect(items[1]).toHaveTextContent('Sipho Dlamini');
  });

  it('says when nobody has checked in yet', async () => {
    adminScannerService.listCheckIns.mockResolvedValue({ data: { content: [] } });
    render(<AttendancePanel eventId={7} />);

    expect(await screen.findByText('No check-ins yet.')).toBeInTheDocument();
  });

  it('reloads when refreshToken changes', async () => {
    const { rerender } = render(<AttendancePanel eventId={7} refreshToken={0} />);
    await waitFor(() => expect(adminScannerService.getSummary).toHaveBeenCalledTimes(1));

    rerender(<AttendancePanel eventId={7} refreshToken={1} />);

    await waitFor(() => expect(adminScannerService.getSummary).toHaveBeenCalledTimes(2));
  });

  it('reloads when Refresh is pressed', async () => {
    render(<AttendancePanel eventId={7} />);
    await screen.findByTestId('attendance-stats');

    fireEvent.click(screen.getByRole('button', { name: /refresh/i }));

    await waitFor(() => expect(adminScannerService.getSummary).toHaveBeenCalledTimes(2));
  });

  it('refreshes on a timer so other scanners\' check-ins appear', async () => {
    vi.useFakeTimers();
    render(<AttendancePanel eventId={7} />);
    await act(async () => {});
    expect(adminScannerService.getSummary).toHaveBeenCalledTimes(1);

    await act(async () => {
      vi.advanceTimersByTime(ATTENDANCE_REFRESH_MS);
    });

    expect(adminScannerService.getSummary).toHaveBeenCalledTimes(2);
  });

  it('stops refreshing after unmount', async () => {
    vi.useFakeTimers();
    const { unmount } = render(<AttendancePanel eventId={7} />);
    await act(async () => {});
    unmount();

    await act(async () => {
      vi.advanceTimersByTime(ATTENDANCE_REFRESH_MS * 3);
    });

    expect(adminScannerService.getSummary).toHaveBeenCalledTimes(1);
  });

  it('keeps the last numbers and warns when a refresh fails', async () => {
    render(<AttendancePanel eventId={7} />);
    await screen.findByTestId('attendance-stats');

    adminScannerService.getSummary.mockRejectedValueOnce(new Error('Network Error'));
    fireEvent.click(screen.getByRole('button', { name: /refresh/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent(/may be out of date/i);
    expect(screen.getByText('37.5% checked in')).toBeInTheDocument();
  });
});
