import type { components } from './api/schema'

type Detail = components['schemas']['InboxPostingDetail']
type Stage = Detail['posting']['stage']

/** While a targeted Run is likely working on a posting, its page re-reads it this often, for at most this long. */
export const POLL_MS = 3000
export const PROCESSING_WINDOW_MS = 10 * 60_000

/** When this tab was given a Run id for each posting: a paste, an attached description or a Restore. */
const queued = new Map<string, number>()

/** Records that this tab was just given a targeted Run's id for the posting, so its page polls for the Run. */
export function markProcessing(postingId: string): void {
  queued.set(postingId, Date.now())
}

/** The stages a posting passes through inside one Run: scored, then its contacts, then its draft. */
const IN_FLIGHT: ReadonlySet<Stage> = new Set<Stage>(['NEW', 'SCORED', 'CONTACTS_READY'])

/**
 * Story 7's polling rule, widened to pastes and attached descriptions, by this tab's own clock only: within 10
 * minutes of this tab receiving a targeted Run's id for the posting, it is being processed while it is `NEW`, and
 * while it is `SCORED` or `CONTACTS_READY` as long as a Run is executing (contacts and the draft come later in the
 * same Run).
 */
export function beingProcessed(detail: Detail, now: number): boolean {
  const { posting } = detail
  const since = queued.get(posting.id)
  if (since === undefined || now - since >= PROCESSING_WINDOW_MS || !IN_FLIGHT.has(posting.stage)) return false
  return posting.stage === 'NEW' || detail.runActive
}
