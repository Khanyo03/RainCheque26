import React from 'react';
import { Camera, Pause, Play, Square } from 'lucide-react';

/** Start, pause, resume and stop buttons, plus camera selection once the camera is open. */
function ScannerControls({
  status, devices, deviceId, onStart, onPause, onResume, onStop, onSelectDevice,
}) {
  const cameraOpen = status === 'scanning' || status === 'paused';

  return (
    <div className="flex flex-wrap items-end gap-3">
      {(status === 'idle' || status === 'error') && (
        <button type="button" onClick={onStart} className="mx-btn-red">
          <Camera className="h-5 w-5" aria-hidden="true" />
          Start camera
        </button>
      )}
      {status === 'starting' && (
        <button type="button" disabled className="mx-btn-red">
          <Camera className="h-5 w-5" aria-hidden="true" />
          Starting camera…
        </button>
      )}
      {status === 'scanning' && (
        <button type="button" onClick={onPause} className="mx-btn">
          <Pause className="h-5 w-5" aria-hidden="true" />
          Pause
        </button>
      )}
      {status === 'paused' && (
        <button type="button" onClick={onResume} className="mx-btn-red">
          <Play className="h-5 w-5" aria-hidden="true" />
          Resume
        </button>
      )}
      {(cameraOpen || status === 'starting') && (
        <button type="button" onClick={onStop} className="mx-btn-black">
          <Square className="h-5 w-5" aria-hidden="true" />
          Stop camera
        </button>
      )}

      {cameraOpen && devices.length > 1 && (
        <div className="min-w-[12rem]">
          <label htmlFor="scanner-camera" className="mx-label">Camera</label>
          <select
            id="scanner-camera"
            value={deviceId}
            onChange={(e) => onSelectDevice(e.target.value)}
            className="mx-select"
          >
            <option value="">Default (back camera)</option>
            {devices.map((d) => (
              <option key={d.deviceId} value={d.deviceId}>{d.label}</option>
            ))}
          </select>
        </div>
      )}
    </div>
  );
}

export default ScannerControls;
