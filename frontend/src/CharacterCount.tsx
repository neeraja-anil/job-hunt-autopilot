/**
 * The longest description the backend takes: a pasted or attached posting's (after HTML tags are stripped) and the
 * ATS scanner's.
 */
export const MAX_DESCRIPTION = 50_000

/** The longest URL the backend takes. */
export const MAX_URL = 2_000

/**
 * "1,234 / 50,000 characters", and a warning when over the limit; `fix` says how to get back under it (by default,
 * "shorten it to submit.").
 */
export function CharacterCount({
  length,
  max,
  fix = 'shorten it to submit.',
}: {
  length: number
  max: number
  fix?: string
}) {
  const over = length > max
  return (
    <p className={over ? 'down' : 'muted'} role={over ? 'alert' : undefined} data-testid="character-count">
      {length.toLocaleString('en-IN')} / {max.toLocaleString('en-IN')} characters
      {over && ` — ${(length - max).toLocaleString('en-IN')} too many; ${fix}`}
    </p>
  )
}
