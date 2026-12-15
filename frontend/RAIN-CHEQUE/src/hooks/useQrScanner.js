import { useCallback, useEffect, useRef, useState } from 'react';
import { BrowserCodeReader, BrowserQRCodeReader } from '@zxing/browser';

/**
 * Camera QR scanning for the admin ticket scanner.
 *
 * - The camera is only requested when start() is called (an explicit admin action).
 * - pause() keeps the camera open but ignores detections; resume() accepts them again.
 * - stop() and unmount release the camera (all video tracks are stopped).
 * - onDetect(text) is called for each decoded QR code while scanning. Callers handle
 *   debouncing and in-flight submissions.
 *
 * status: 'idle' | 'starting' | 'scanning' | 'paused' | 'error'
 * error:  null | 'permission-denied' | 'no-camera' | 'camera-in-use' | 'insecure-context'
 *         | 'unsupported' | 'unknown'
 */
export const SCAN_DELAY_MS = 250;

export function classifyCameraError(err) {
  const name = err?.name || '';
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError' || name === 'SecurityError') {
    return 'permission-denied';
  }
  if (name === 'NotFoundError' || name === 'DevicesNotFoundError' || name === 'OverconstrainedError') {
    return 'no-camera';
  }
  if (name === 'NotReadableError' || name === 'TrackStartError' || name === 'AbortError') {
    return 'camera-in-use';
  }
  return 'unknown';
}

/** Returns an error code if this browser cannot open a camera at all, otherwise null. */
export function cameraSupportError() {
  if (typeof window !== 'undefined' && window.isSecureContext === false) {
    return 'insecure-context';
  }
  if (typeof navigator === 'undefined' || !navigator.mediaDevices
      || typeof navigator.mediaDevices.getUserMedia !== 'function') {
    return 'unsupported';
  }
  return null;
}

function stopVideoTracks(video) {
  const stream = video?.srcObject;
  if (stream && typeof stream.getTracks === 'function') {
    stream.getTracks().forEach((track) => track.stop());
  }
  if (video) {
    try {
      video.srcObject = null;
    } catch {
      // Older browsers without srcObject support.
    }
  }
}

export default function useQrScanner({ videoRef, onDetect }) {
  const [status, setStatus] = useState('idle');
  const [error, setError] = useState(null);
  const [devices, setDevices] = useState([]);
  const [deviceId, setDeviceIdState] = useState('');

  const controlsRef = useRef(null);
  // React clears videoRef before unmount cleanups run, so keep the element the camera is attached to.
  const activeVideoRef = useRef(null);
  const pausedRef = useRef(false);
  const onDetectRef = useRef(onDetect);
  const runIdRef = useRef(0);

  useEffect(() => {
    onDetectRef.current = onDetect;
  }, [onDetect]);

  const release = useCallback(() => {
    runIdRef.current += 1;
    const controls = controlsRef.current;
    controlsRef.current = null;
    if (controls) {
      try {
        controls.stop();
      } catch {
        // Already stopped.
      }
    }
    stopVideoTracks(activeVideoRef.current || videoRef.current);
    activeVideoRef.current = null;
  }, [videoRef]);

  const startWith = useCallback(async (selectedDeviceId) => {
    const unsupported = cameraSupportError();
    if (unsupported) {
      setError(unsupported);
      setStatus('error');
      return;
    }

    release();
    const runId = runIdRef.current;
    pausedRef.current = false;
    setError(null);
    setStatus('starting');

    const constraints = selectedDeviceId
      ? { video: { deviceId: { exact: selectedDeviceId } }, audio: false }
      : { video: { facingMode: { ideal: 'environment' } }, audio: false };

    const video = videoRef.current;
    activeVideoRef.current = video;

    try {
      const reader = new BrowserQRCodeReader(undefined, { delayBetweenScanAttempts: SCAN_DELAY_MS });
      const controls = await reader.decodeFromConstraints(constraints, video, (result) => {
        if (result && !pausedRef.current && runIdRef.current === runId) {
          onDetectRef.current?.(result.getText());
        }
      });

      if (runIdRef.current !== runId) {
        // stop() or unmount happened while the camera was opening.
        controls.stop();
        return;
      }
      controlsRef.current = controls;
      setStatus('scanning');

      // Device labels are only available after permission has been granted.
      try {
        const inputs = await BrowserCodeReader.listVideoInputDevices();
        if (runIdRef.current === runId) {
          setDevices(inputs.map((d, i) => ({ deviceId: d.deviceId, label: d.label || `Camera ${i + 1}` })));
        }
      } catch {
        // Camera selection is optional.
      }
    } catch (err) {
      if (runIdRef.current !== runId) {
        return;
      }
      release();
      setError(classifyCameraError(err));
      setStatus('error');
    }
  }, [release, videoRef]);

  const start = useCallback(() => startWith(deviceId), [startWith, deviceId]);

  const pause = useCallback(() => {
    if (controlsRef.current) {
      pausedRef.current = true;
      setStatus('paused');
    }
  }, []);

  const resume = useCallback(() => {
    if (controlsRef.current) {
      pausedRef.current = false;
      setStatus('scanning');
    }
  }, []);

  const stop = useCallback(() => {
    release();
    pausedRef.current = false;
    setStatus('idle');
  }, [release]);

  const selectDevice = useCallback((nextDeviceId) => {
    setDeviceIdState(nextDeviceId);
    if (controlsRef.current) {
      startWith(nextDeviceId);
    }
  }, [startWith]);

  // Release the camera when the component using the hook unmounts (including navigation).
  useEffect(() => release, [release]);

  return { status, error, devices, deviceId, start, pause, resume, stop, selectDevice };
}
