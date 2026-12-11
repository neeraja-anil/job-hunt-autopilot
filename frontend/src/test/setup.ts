import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'

// Node's Request (which jsdom leaves in place) rejects relative URLs; a browser resolves them against the page, as
// the API client relies on (`/api/...`, same origin). Installed before any test imports the client.
const NodeRequest = globalThis.Request
globalThis.Request = class extends NodeRequest {
  constructor(input: RequestInfo | URL, init?: RequestInit) {
    super(typeof input === 'string' ? new URL(input, window.location.href) : input, init)
  }
}

// jsdom does not implement scrolling; the hash router scrolls to the top on every route change.
window.scrollTo = () => {}

afterEach(() => {
  cleanup()
  window.location.hash = ''
})
