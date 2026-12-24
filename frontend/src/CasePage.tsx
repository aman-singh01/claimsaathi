import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { ApiError, currentRun, followProgress, getCase, getClaim, isBusy, startAudit, type CaseDetail, type ProgressEvent } from './api'
import { Results } from './Results'
import { ReviewForm } from './ReviewForm'
import { Upload } from './Upload'

export function CasePage() {
  const id = useParams().id!
  const client = useQueryClient()
  const [editing, setEditing] = useState(false)
  const [replacing, setReplacing] = useState(false)
  const found = useQuery({ queryKey: ['case', id], queryFn: () => getCase(id) })
  const reload = () => client.invalidateQueries({ queryKey: ['case', id] })

  if (found.isPending) return <main className="narrow"><p>Opening the claim…</p></main>
  if (found.isError) {
    const gone = found.error instanceof ApiError && [400, 401, 404].includes(found.error.status)
    return (
      <main className="narrow">
        <h1>{gone ? 'This claim is not available' : 'The claim could not be opened'}</h1>
        <p>{gone ? 'It may have expired, or it was opened in another browser. Sample claims are deleted after a while.' : found.error.message}</p>
        {gone ? <Link to="/">Start a new sample claim</Link> : <button onClick={() => found.refetch()}>Try again</button>}
      </main>
    )
  }
  const detail = found.data
  if (isBusy(detail.summary.status)) return <Progress key={id} id={id} onStopped={reload} />
  // Details and results from before must not flash up when the new ones are ready
  const started = async () => {
    client.removeQueries({ queryKey: ['report', id] })
    client.removeQueries({ queryKey: ['claim', id] })
    await reload()
    setEditing(false)
    setReplacing(false)
  }
  if (replacing) return <Upload detail={detail} onChanged={reload} onStarted={started} onBack={() => setReplacing(false)} />
  if (detail.summary.status === 'READY' && !editing) return <Results detail={detail} onEdit={() => setEditing(true)} />
  if (detail.summary.status === 'NEEDS_REVIEW' || editing) return <Review detail={detail} onStarted={started} onReplace={() => setReplacing(true)} />
  return <Upload detail={detail} onChanged={reload} onStarted={started} />
}

/** Live steps from the server. The connection ends every two minutes, so it carries on after the last step seen. */
function Progress({ id, onStopped }: { id: string; onStopped: () => Promise<unknown> }) {
  const [events, setEvents] = useState<ProgressEvent[]>([])
  const steps = currentRun(events)
  useEffect(() => {
    const stop = new AbortController()
    let last = 0
    const run = async () => {
      while (!stop.signal.aborted) {
        try {
          await followProgress(id, last, stop.signal, (event) => {
            last = event.id
            setEvents((seen) => [...seen, event])
          })
        } catch {
          await new Promise((resolve) => setTimeout(resolve, 2000))
        }
        if (!stop.signal.aborted) await onStopped()
      }
    }
    void run()
    return () => {
      stop.abort()
      setEvents([])
    }
    // onStopped is new on every render but always does the same
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id])
  return (
    <main className="narrow">
      <h1>Reading the claim</h1>
      <ol className="steps" aria-live="polite">
        {steps.map((step, i) => (
          <li key={step.id} className={i === steps.length - 1 ? 'now' : undefined}>{step.message}</li>
        ))}
      </ol>
      {steps.at(-1)?.message.startsWith('AI') && <p className="quiet">This can take several minutes. You can leave this page open.</p>}
    </main>
  )
}

interface ReviewProps {
  detail: CaseDetail
  onStarted: () => Promise<unknown>
  onReplace: () => void
}

function Review({ detail, onStarted, onReplace }: ReviewProps) {
  const { id } = detail.summary
  const sample = Boolean(useLocation().state?.sample) && detail.summary.status === 'NEEDS_REVIEW'
  const claim = useQuery({ queryKey: ['claim', id], queryFn: () => getClaim(id) })
  // The sample's details are already checked, so it goes straight on to its results
  const { mutate, isIdle, isError } = useMutation({ mutationFn: () => startAudit(id), onSuccess: onStarted })
  useEffect(() => {
    if (sample && isIdle) mutate()
  }, [sample, isIdle, mutate])

  if (claim.isError) {
    return (
      <main className="narrow">
        <h1>The claim details could not be loaded</h1>
        <p>{claim.error.message}</p>
        <button onClick={() => claim.refetch()}>Try again</button>
      </main>
    )
  }
  if (claim.isPending || (sample && !isError)) return <main className="narrow"><p>Opening the claim details…</p></main>
  return <ReviewForm detail={detail} claim={claim.data} onStarted={onStarted} onReplace={onReplace} />
}
