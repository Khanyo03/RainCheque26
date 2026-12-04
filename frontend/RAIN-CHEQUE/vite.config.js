import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    open: true
  },
  css: {
    postcss: './postcss.config.js',
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.js'],
    // Tests never open real sockets, even if a local .env enables realtime.
    env: { VITE_REALTIME_ENABLED: 'false' },
  }
})