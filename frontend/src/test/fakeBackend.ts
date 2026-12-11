import { vi } from 'vitest'

/** Answers one request, or undefined to fall through to a 404. */
export type Route = (request: Request, url: URL) => Response | undefined | Promise<Response | undefined>

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

export function problem(status: number): Response {
  return new Response(JSON.stringify({ status, title: 'Error' }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  })
}

/**
 * Stubs `fetch` for one test (vitest restores it afterwards): `route` answers what it knows, anything else is a 404,
 * so no test ever reaches a real backend. Returns the mock, to inspect the requests made.
 */
export function stubBackend(route: Route) {
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const request = new Request(input, init)
    return (await route(request, new URL(request.url))) ?? problem(404)
  })
  vi.stubGlobal('fetch', fetch)
  return fetch
}
