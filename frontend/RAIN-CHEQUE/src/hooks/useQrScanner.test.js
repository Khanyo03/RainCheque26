import { describe, it, expect, afterEach } from 'vitest';

vi.mock('@zxing/browser', () => ({
  BrowserQRCodeReader: class {},
  BrowserCodeReader: { listVideoInputDevices: async () => [] },
}));

import { classifyCameraError, cameraSupportError } from './useQrScanner';

describe('classifyCameraError', () => {
  it.each([
    ['NotAllowedError', 'permission-denied'],
    ['SecurityError', 'permission-denied'],
    ['NotFoundError', 'no-camera'],
    ['OverconstrainedError', 'no-camera'],
    ['NotReadableError', 'camera-in-use'],
    ['AbortError', 'camera-in-use'],
    ['SomethingElse', 'unknown'],
  ])('maps %s to %s', (name, expected) => {
    expect(classifyCameraError({ name })).toBe(expected);
  });

  it('handles errors without a name', () => {
    expect(classifyCameraError(undefined)).toBe('unknown');
    expect(classifyCameraError(new Error('x'))).toBe('unknown');
  });
});

describe('cameraSupportError', () => {
  const originalMediaDevices = Object.getOwnPropertyDescriptor(navigator, 'mediaDevices');

  afterEach(() => {
    Object.defineProperty(window, 'isSecureContext', { value: true, configurable: true });
    if (originalMediaDevices) {
      Object.defineProperty(navigator, 'mediaDevices', originalMediaDevices);
    } else {
      Object.defineProperty(navigator, 'mediaDevices', { value: undefined, configurable: true });
    }
  });

  it('requires a secure context', () => {
    Object.defineProperty(window, 'isSecureContext', { value: false, configurable: true });
    Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia() {} }, configurable: true });
    expect(cameraSupportError()).toBe('insecure-context');
  });

  it('requires getUserMedia', () => {
    Object.defineProperty(window, 'isSecureContext', { value: true, configurable: true });
    Object.defineProperty(navigator, 'mediaDevices', { value: undefined, configurable: true });
    expect(cameraSupportError()).toBe('unsupported');
  });

  it('passes when the camera API is available', () => {
    Object.defineProperty(window, 'isSecureContext', { value: true, configurable: true });
    Object.defineProperty(navigator, 'mediaDevices', { value: { getUserMedia() {} }, configurable: true });
    expect(cameraSupportError()).toBeNull();
  });
});
