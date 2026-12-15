import React from 'react';
import { render, screen, waitFor, fireEvent, act } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import { describe, it, expect, vi, beforeEach } from 'vitest';

const zx = vi.hoisted(() => ({
  controls: { stop: vi.fn() },
  decode: vi.fn(),
  listDevices: vi.fn(),
  callback: null,
}));

vi.mock('@zxing/browser', () => ({
  BrowserQRCodeReader: class {
    decodeFromConstraints(...args) {
      return zx.decode(...args);
    }
  },
  BrowserCodeReader: {
    listVideoInputDevices: (...args) => zx.listDevices(...args),
  },
}));

vi.mock('../services/api', () => ({
  default: {},
  adminScannerService: {
    listEvents: vi.fn(),
    getEvent: vi.fn(),
    scan: vi.fn(),
    getSummary: vi.fn(),
    listCheckIns: vi.fn(),
  },
}));

import AdminTicketScannerPage from './AdminTicketScannerPage';
import { adminScannerService } from '../services/api';

const EVENT = {
  id: 7,
  title: 'Summer Fest',
  startTime: '2026-12-20T18:00:00',
  endTime: '2026-12-20T23:00:00',
  status: 'PUBLISHED',
  venueName: 'Green Point Park',
};

function renderAt(path) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/admin/scanner" element={<AdminTicketScannerPage />} />
        <Route path="/admin/events/:id/scanner" element={<AdminTicketScannerPage />} />
      </Routes>
    </MemoryRouter>
  );
}

async function openScanner() {
  renderAt('/admin/events/7/scanner');
  await screen.findByRole('heading', { name: 'Summer Fest' });
}

async function startCamera() {
  fireEvent.click(screen.getByRole('button', { name: /start camera/i }));
  await screen.findByRole('button', { name: /pause/i });
}

async function detect(text) {
  await act(async () => {
    zx.callback({ getText: () => text }, undefined);
  });
}

function scanResult() {
  return screen.getByTestId('scan-result');
}

describe('AdminTicketScannerPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    zx.callback = null;
    zx.decode.mockImplementation((constraints, video, cb) => {
      zx.callback = cb;
      return Promise.resolve(zx.controls);
    });
    zx.listDevices.mockResolvedValue([]);
    Object.defineProperty(window, 'isSecureContext', { value: true, configurable: true });
    Object.defineProperty(navigator, 'mediaDevices', {
      value: { getUserMedia: vi.fn() },
      configurable: true,
    });
    adminScannerService.listEvents.mockResolvedValue({ data: { content: [EVENT] } });
    adminScannerService.getEvent.mockResolvedValue({ data: EVENT });
    adminScannerService.getSummary.mockResolvedValue({
      data: { eventId: 7, totalEligibleTickets: 10, checkedInCount: 0, notCheckedInCount: 10, checkInPercentage: 0 },
    });
    adminScannerService.listCheckIns.mockResolvedValue({ data: { content: [] } });
  });

  describe('camera', () => {
    it('does not request the camera until Start camera is pressed', async () => {
      await openScanner();
      expect(zx.decode).not.toHaveBeenCalled();
      expect(screen.getByText('Camera is off')).toBeInTheDocument();

      await startCamera();

      expect(zx.decode).toHaveBeenCalledTimes(1);
      const [constraints] = zx.decode.mock.calls[0];
      expect(constraints.video.facingMode).toEqual({ ideal: 'environment' });
      expect(constraints.audio).toBe(false);
    });

    it('shows a permission-denied message and lets the admin retry', async () => {
      zx.decode.mockRejectedValueOnce(Object.assign(new Error('denied'), { name: 'NotAllowedError' }));
      await openScanner();

      fireEvent.click(screen.getByRole('button', { name: /start camera/i }));

      expect(await screen.findByRole('alert')).toHaveTextContent(/camera access was blocked/i);
      expect(screen.getByRole('button', { name: /start camera/i })).toBeInTheDocument();
    });

    it('shows a message when no camera is available', async () => {
      zx.decode.mockRejectedValueOnce(Object.assign(new Error('none'), { name: 'NotFoundError' }));
      await openScanner();

      fireEvent.click(screen.getByRole('button', { name: /start camera/i }));

      expect(await screen.findByRole('alert')).toHaveTextContent(/no camera was found/i);
    });

    it('shows a message when the camera is in use elsewhere', async () => {
      zx.decode.mockRejectedValueOnce(Object.assign(new Error('busy'), { name: 'NotReadableError' }));
      await openScanner();

      fireEvent.click(screen.getByRole('button', { name: /start camera/i }));

      expect(await screen.findByRole('alert')).toHaveTextContent(/being used by another app/i);
    });

    it('explains when the browser cannot open a camera', async () => {
      Object.defineProperty(navigator, 'mediaDevices', { value: undefined, configurable: true });
      await openScanner();

      fireEvent.click(screen.getByRole('button', { name: /start camera/i }));

      expect(await screen.findByRole('alert')).toHaveTextContent(/this browser cannot open a camera/i);
      expect(zx.decode).not.toHaveBeenCalled();
    });

    it('stop releases the camera', async () => {
      await openScanner();
      await startCamera();

      fireEvent.click(screen.getByRole('button', { name: /stop camera/i }));

      expect(zx.controls.stop).toHaveBeenCalled();
      expect(screen.getByRole('button', { name: /start camera/i })).toBeInTheDocument();
    });

    it('stops the camera and its video tracks when the page unmounts', async () => {
      const track = { stop: vi.fn() };
      zx.decode.mockImplementation((constraints, video, cb) => {
        zx.callback = cb;
        Object.defineProperty(video, 'srcObject', {
          value: { getTracks: () => [track] },
          writable: true,
          configurable: true,
        });
        return Promise.resolve(zx.controls);
      });
      const { unmount } = renderAt('/admin/events/7/scanner');
      await screen.findByRole('heading', { name: 'Summer Fest' });
      await startCamera();

      unmount();

      expect(zx.controls.stop).toHaveBeenCalled();
      expect(track.stop).toHaveBeenCalled();
    });

    it('offers camera selection when several cameras exist', async () => {
      zx.listDevices.mockResolvedValue([
        { deviceId: 'front', label: 'Front camera' },
        { deviceId: 'back', label: 'Back camera' },
      ]);
      await openScanner();
      await startCamera();

      const select = await screen.findByLabelText('Camera');
      fireEvent.change(select, { target: { value: 'back' } });

      await waitFor(() => expect(zx.decode).toHaveBeenCalledTimes(2));
      expect(zx.decode.mock.calls[1][0].video.deviceId).toEqual({ exact: 'back' });
      expect(zx.controls.stop).toHaveBeenCalled();
    });
  });

  describe('scanning', () => {
    it('submits the decoded QR text and announces an admitted ticket', async () => {
      adminScannerService.scan.mockResolvedValue({
        data: {
          result: 'VALID_CHECKED_IN',
          admitted: true,
          message: 'Ticket accepted. Customer checked in.',
          ticketReference: 'TKT-ABC123',
          ticketType: 'General Admission',
          holderName: 'Thandi Mokoena',
          checkedInAt: '2026-12-20T16:31:07Z',
        },
      });
      await openScanner();
      await startCamera();

      await detect('signed-payload-1');

      expect(adminScannerService.scan).toHaveBeenCalledWith(7, 'signed-payload-1');
      expect(scanResult()).toHaveAttribute('aria-live', 'assertive');
      expect(scanResult()).toHaveTextContent('Admit: checked in');
      expect(scanResult()).toHaveTextContent('Thandi Mokoena');
      expect(scanResult()).toHaveTextContent('General Admission');
      expect(scanResult()).toHaveTextContent('TKT-ABC123');
    });

    it('refreshes attendance after a successful check-in, but not after a rejection', async () => {
      await openScanner();
      await waitFor(() => expect(adminScannerService.getSummary).toHaveBeenCalledTimes(1));
      await startCamera();

      adminScannerService.scan.mockResolvedValueOnce({ data: { result: 'ALREADY_CHECKED_IN', admitted: false } });
      await detect('used-ticket');
      expect(adminScannerService.getSummary).toHaveBeenCalledTimes(1);

      adminScannerService.getSummary.mockResolvedValue({
        data: { eventId: 7, totalEligibleTickets: 10, checkedInCount: 1, notCheckedInCount: 9, checkInPercentage: 10 },
      });
      adminScannerService.scan.mockResolvedValueOnce({ data: { result: 'VALID_CHECKED_IN', admitted: true } });
      await detect('new-ticket');

      await waitFor(() => expect(adminScannerService.getSummary).toHaveBeenCalledTimes(2));
      expect(await screen.findByText('10% checked in')).toBeInTheDocument();
    });

    it.each([
      ['ALREADY_CHECKED_IN', 'Do not admit: already used'],
      ['INVALID_TICKET', 'Do not admit: invalid ticket'],
      ['WRONG_EVENT', 'Do not admit: wrong event'],
      ['CANCELLED', 'Do not admit: cancelled'],
      ['REFUNDED', 'Do not admit: refunded'],
      ['PAYMENT_NOT_CONFIRMED', 'Do not admit: payment not confirmed'],
    ])('shows %s as a rejection', async (code, heading) => {
      adminScannerService.scan.mockResolvedValue({ data: { result: code, admitted: false, message: 'x' } });
      await openScanner();
      await startCamera();

      await detect('payload');

      expect(scanResult()).toHaveTextContent(heading);
      expect(scanResult()).not.toHaveTextContent('Admit: checked in');
    });

    it('sends one request per QR code while it stays in front of the camera', async () => {
      let resolveScan;
      adminScannerService.scan.mockImplementation(() => new Promise((resolve) => { resolveScan = resolve; }));
      await openScanner();
      await startCamera();

      await detect('payload-a');
      await detect('payload-a');
      await detect('payload-b');
      expect(adminScannerService.scan).toHaveBeenCalledTimes(1);

      await act(async () => {
        resolveScan({ data: { result: 'VALID_CHECKED_IN', admitted: true } });
      });

      await detect('payload-a');
      expect(adminScannerService.scan).toHaveBeenCalledTimes(1);

      adminScannerService.scan.mockResolvedValue({ data: { result: 'VALID_CHECKED_IN', admitted: true } });
      await detect('payload-b');
      expect(adminScannerService.scan).toHaveBeenCalledTimes(2);
      expect(adminScannerService.scan).toHaveBeenLastCalledWith(7, 'payload-b');
    });

    it('ignores detections while paused', async () => {
      adminScannerService.scan.mockResolvedValue({ data: { result: 'VALID_CHECKED_IN', admitted: true } });
      await openScanner();
      await startCamera();

      fireEvent.click(screen.getByRole('button', { name: /pause/i }));
      await detect('payload');
      expect(adminScannerService.scan).not.toHaveBeenCalled();

      fireEvent.click(screen.getByRole('button', { name: /resume/i }));
      await detect('payload');
      expect(adminScannerService.scan).toHaveBeenCalledTimes(1);
    });

    it('says the ticket was not checked in when the server is unreachable, and allows a retry', async () => {
      adminScannerService.scan.mockRejectedValueOnce(new Error('Network Error'));
      adminScannerService.scan.mockResolvedValueOnce({ data: { result: 'VALID_CHECKED_IN', admitted: true } });
      await openScanner();
      await startCamera();

      await detect('payload');
      expect(scanResult()).toHaveTextContent(/was NOT checked in/);

      await detect('payload');
      expect(adminScannerService.scan).toHaveBeenCalledTimes(2);
      expect(scanResult()).toHaveTextContent('Admit: checked in');
    });

    it('explains a 403 from the scan endpoint', async () => {
      adminScannerService.scan.mockRejectedValue({ response: { status: 403 } });
      await openScanner();
      await startCamera();

      await detect('payload');

      expect(scanResult()).toHaveTextContent(/not authorised to scan tickets for this event/i);
    });
  });

  describe('events', () => {
    it('shows the event header from the scanner API', async () => {
      await openScanner();
      expect(screen.getByText(/Green Point Park/)).toBeInTheDocument();
      expect(adminScannerService.getEvent).toHaveBeenCalledWith(7);
    });

    it('shows not authorised and no scanner when the backend returns 403', async () => {
      adminScannerService.getEvent.mockRejectedValue({ response: { status: 403 } });
      renderAt('/admin/events/7/scanner');

      expect(await screen.findByText('Not authorised')).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /start camera/i })).not.toBeInTheDocument();
    });

    it('shows not found for an unknown or malformed event id', async () => {
      renderAt('/admin/events/abc/scanner');
      expect(await screen.findByText('Event not found.')).toBeInTheDocument();
      expect(adminScannerService.getEvent).not.toHaveBeenCalled();
    });

    it('lists only the scannable events and opens the selected one', async () => {
      adminScannerService.listEvents.mockResolvedValue({
        data: { content: [EVENT, { ...EVENT, id: 9, title: 'Jazz Night' }] },
      });
      adminScannerService.getEvent.mockImplementation((id) =>
        Promise.resolve({ data: id === 9 ? { ...EVENT, id: 9, title: 'Jazz Night' } : EVENT }));
      renderAt('/admin/scanner');

      const select = await screen.findByLabelText('Event');
      expect(screen.getByText('Choose an event to start scanning.')).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /start camera/i })).not.toBeInTheDocument();

      fireEvent.change(select, { target: { value: '9' } });

      expect(await screen.findByRole('heading', { name: 'Jazz Night' })).toBeInTheDocument();
      expect(adminScannerService.getEvent).toHaveBeenCalledWith(9);
    });

    it('tells admins with no assigned events what to do', async () => {
      adminScannerService.listEvents.mockResolvedValue({ data: { content: [] } });
      renderAt('/admin/scanner');

      expect(await screen.findByText(/you have no events to scan/i)).toBeInTheDocument();
    });
  });
});
