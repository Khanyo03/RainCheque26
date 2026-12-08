// Fails if anything that looks like a server secret could reach the browser
// bundle. Vite inlines every VITE_* value into public JS (FR-7).
import fs from 'node:fs';
import path from 'node:path';

const ROOT = process.cwd();
const SELF = path.resolve(ROOT, 'src/config/secretLeakGuard.test.js');

const SECRET_PATTERNS = [
  /VITE_\w*(SECRET|PRIVATE|PASSWORD|SERVICE_ACCOUNT)/i,
  /\bsk_(live|test)_/,
  /\bwhsec_/,
  /-----BEGIN [A-Z ]*PRIVATE KEY-----/,
];

// Public, browser-safe build args. Add here only after checking the value is public.
const PUBLIC_BUILD_ARGS = new Set([
  'VITE_API_BASE_URL',
  'VITE_GOOGLE_MAPS_API_KEY',
  'VITE_GOOGLE_MAPS_MAP_ID',
  'VITE_MAP_DEFAULT_LAT',
  'VITE_MAP_DEFAULT_LNG',
  'VITE_MAP_DEFAULT_ZOOM',
  'VITE_MAP_MAX_BOUNDS_SPAN',
  'VITE_MAP_BOUNDS_DEBOUNCE_MS',
  'VITE_PLACES_ENABLED',
  'VITE_REALTIME_ENABLED',
  'VITE_REALTIME_URL',
  'VITE_PAYSTACK_PUBLIC_KEY',
]);

const listFiles = (dir) =>
  fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const p = path.join(dir, e.name);
    return e.isDirectory() ? listFiles(p) : /\.(jsx?|tsx?|json|css|html)$/.test(e.name) ? [p] : [];
  });

export const findSecretLike = (text) => SECRET_PATTERNS.filter((re) => re.test(text)).map(String);

describe('secret leak guard', () => {
  it('detects the patterns it is meant to catch', () => {
    expect(findSecretLike('VITE_PAYSTACK_SECRET_KEY=x')).not.toHaveLength(0);
    expect(findSecretLike('const k = "sk_live_abc"')).not.toHaveLength(0);
    expect(findSecretLike('VITE_PAYSTACK_PUBLIC_KEY=pk_test_1')).toHaveLength(0);
  });

  it('finds no server-secret patterns in src/ or .env.example', () => {
    const files = listFiles(path.join(ROOT, 'src')).filter((f) => path.resolve(f) !== SELF);
    const envExample = path.join(ROOT, '.env.example');
    if (fs.existsSync(envExample)) files.push(envExample);
    const hits = files
      .map((f) => ({ file: path.relative(ROOT, f), found: findSecretLike(fs.readFileSync(f, 'utf8')) }))
      .filter((h) => h.found.length > 0);
    expect(hits).toEqual([]);
  });

  it('Dockerfile build args are only allow-listed public VITE_* values', () => {
    const dockerfile = fs.readFileSync(path.join(ROOT, 'Dockerfile'), 'utf8');
    const args = [...dockerfile.matchAll(/^\s*ARG\s+([A-Za-z0-9_]+)/gm)].map((m) => m[1]);
    expect(args.length).toBeGreaterThan(0);
    expect(args.filter((a) => !PUBLIC_BUILD_ARGS.has(a))).toEqual([]);
  });
});
