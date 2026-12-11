import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api/client'
import type { components } from './api/schema'
import { problemText } from './format'

export type ResumeVersion = components['schemas']['ResumeVersionView']

export type ResumeVersionsState =
  | { kind: 'loading' }
  | { kind: 'ready'; versions: ResumeVersion[] }
  | { kind: 'error'; message: string }

/** The largest resume the backend stores: 10 MB. */
export const MAX_RESUME_BYTES = 10 * 1024 * 1024

/** Where a version opens: its PDF, served inline by its hash. */
export function resumeHref(hash: string): string {
  return `/api/resumes/${encodeURIComponent(hash)}`
}

/** "212 KB", "1.4 MB". */
export function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  const kb = Math.round(bytes / 1024)
  if (kb < 1024) return `${kb} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

/** Every stored resume version, newest first, and a way to read them again; only the latest answer is applied. */
export function useResumeVersions(): { state: ResumeVersionsState; reload: () => void } {
  const [state, setState] = useState<ResumeVersionsState>({ kind: 'loading' })
  const requested = useRef(0)

  const reload = useCallback(() => {
    const seq = ++requested.current
    api
      .GET('/api/resumes')
      .then((result) => {
        if (seq !== requested.current) return
        if (result.data) setState({ kind: 'ready', versions: result.data.versions })
        else setState({ kind: 'error', message: problemText(result.error, result.response.status) })
      })
      .catch((err: unknown) => {
        if (seq === requested.current) setState({ kind: 'error', message: String(err) })
      })
  }, [])

  useEffect(() => {
    reload()
  }, [reload])

  return { state, reload }
}
