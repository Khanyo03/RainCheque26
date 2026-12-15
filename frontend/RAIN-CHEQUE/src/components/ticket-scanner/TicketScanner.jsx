import React, { useCallback, useRef, useState } from 'react';
import { CameraOff, Loader } from 'lucide-react';
import { adminScannerService } from '../../services/api';
import useQrScanner from '../../hooks/useQrScanner';
import ScannerControls from './ScannerControls';
import ScanResult from './ScanResult';

/** A QR code held in front of the camera is decoded repeatedly; ignore the same code for this long. */
export const REPEAT_COOLDOWN_MS = 3000;

const CAMERA_ERRORS = {
  'permission-denied':
    'Camera access was blocked. Allow camera access for this site in your browser settings, then press Start camera again.',
  'no-camera': 'No camera was found on this device.',
  'camera-in-use': 'The camera is being used by another app or browser tab. Close it, then press Start camera again.',
  'insecure-context': 'The camera only works on a secure (HTTPS) connection.',
  unsupported: 'This browser cannot open a camera. Use a recent version of Chrome, Edge, Firefox or Safari.',
  unknown: 'The camera could not be started. Press Start camera to try again.',
};

/** Message for a failed scan request. The ticket is never assumed checked in. */
export function scanErrorMessage(err) {
  const status = err?.response?.status;
  if (status === 403) return 'You are not authorised to scan tickets for this event.';
  if (status === 400) return 'This QR code could not be read as a ticket. Do not admit.';
  if (status === 429) return 'Too many scans in a short time. Wait a moment, then scan again.';
  if (!err?.response) return 'Could not reach the server. The ticket was NOT checked in. Scan it again.';
  return 'The server could not complete the scan. The ticket was NOT checked in. Scan it again.';
}

/**
 * Camera preview, controls and the latest result for one event. Mount with key={eventId}
 * so switching events releases the camera and clears the previous result.
 */
function TicketScanner({ eventId, onCheckedIn }) {
  const videoRef = useRef(null);
  const inFlightRef = useRef(false);
  const lastRef = useRef({ payload: null, at: 0 });
  const [result, setResult] = useState(null);
  const [submitting, setSubmitting] = useState(false);

  const handleDetect = useCallback(async (payload) => {
    if (!payload || inFlightRef.current) return;
    const now = Date.now();
    if (payload === lastRef.current.payload && now - lastRef.current.at < REPEAT_COOLDOWN_MS) return;

    inFlightRef.current = true;
    lastRef.current = { payload, at: now };
    setSubmitting(true);
    try {
      const response = await adminScannerService.scan(eventId, payload);
      setResult({ kind: 'response', data: response.data });
      lastRef.current = { payload, at: Date.now() };
      if (response.data?.result === 'VALID_CHECKED_IN') {
        onCheckedIn?.();
      }
    } catch (err) {
      setResult({ kind: 'error', message: scanErrorMessage(err) });
      // Allow an immediate retry of the same ticket after a failed request.
      lastRef.current = { payload: null, at: 0 };
    } finally {
      inFlightRef.current = false;
      setSubmitting(false);
    }
  }, [eventId, onCheckedIn]);

  const scanner = useQrScanner({ videoRef, onDetect: handleDetect });
  const cameraOpen = scanner.status === 'scanning' || scanner.status === 'paused';

  return (
    <div className="grid gap-6 lg:grid-cols-2">
      <div className="space-y-4">
        <div className="relative aspect-video w-full overflow-hidden border-4 border-black bg-black shadow-brutal">
          <video
            ref={videoRef}
            className={`h-full w-full object-cover ${cameraOpen ? '' : 'invisible'}`}
            muted
            playsInline
            aria-label="Camera preview"
          />
          {!cameraOpen && (
            <div className="absolute inset-0 flex flex-col items-center justify-center gap-2 p-6 text-center text-white">
              {scanner.status === 'starting' ? (
                <Loader className="h-10 w-10 animate-spin" aria-hidden="true" />
              ) : (
                <CameraOff className="h-10 w-10" aria-hidden="true" />
              )}
              <p className="font-display uppercase tracking-tight">
                {scanner.status === 'starting' ? 'Waiting for camera permission…' : 'Camera is off'}
              </p>
            </div>
          )}
          {scanner.status === 'paused' && (
            <div className="absolute inset-x-0 top-0 bg-black/80 py-2 text-center font-display uppercase tracking-widest text-white">
              Paused
            </div>
          )}
        </div>

        <ScannerControls
          status={scanner.status}
          devices={scanner.devices}
          deviceId={scanner.deviceId}
          onStart={scanner.start}
          onPause={scanner.pause}
          onResume={scanner.resume}
          onStop={scanner.stop}
          onSelectDevice={scanner.selectDevice}
        />

        {scanner.status === 'error' && scanner.error && (
          <div role="alert" className="border-4 border-black bg-yellow-300 p-4 text-sm font-bold text-black">
            {CAMERA_ERRORS[scanner.error] || CAMERA_ERRORS.unknown}
          </div>
        )}
      </div>

      <div className="space-y-3">
        <ScanResult result={result} />
        {submitting && (
          <p className="flex items-center gap-2 text-sm font-bold" aria-live="polite">
            <Loader className="h-4 w-4 animate-spin" aria-hidden="true" />
            Checking ticket…
          </p>
        )}
      </div>
    </div>
  );
}

export default TicketScanner;
