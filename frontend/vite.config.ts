/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      // Host header stays localhost:5173 (no changeOrigin), which the backend's local-only guard accepts.
      '/api': 'http://127.0.0.1:8080',
    },
  },
  // Component tests (`npm test`): jsdom, with fetch stubbed per test; they never call the backend.
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    unstubGlobals: true,
  },
})
