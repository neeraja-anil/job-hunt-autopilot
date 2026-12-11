import createClient from 'openapi-fetch'
import type { paths } from './schema'

/**
 * Typed client for the backend API. All request and response types come from `schema.d.ts`, which `gen:api`
 * generates from `openapi.json` (the backend's committed OpenAPI snapshot). Never hand-write API types.
 * Same-origin: the Vite dev server proxies `/api` to the backend; in production Spring Boot serves this app.
 * `fetch` is looked up on every call rather than captured once, so component tests can stub it.
 */
export const api = createClient<paths>({ fetch: (request) => globalThis.fetch(request) })
