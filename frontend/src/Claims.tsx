import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, Navigate, useNavigate } from 'react-router'
import { createCase, deleteCase, listCases, type CaseStatus, type CaseSummary } from './api'
import { useSession } from './session'
import { date } from './text'

const STATUS: Record<CaseStatus, string> = {
  DRAFT: 'Waiting for documents',
  PROCESSING: 'Reading the documents',
  NEEDS_REVIEW: 'Ready for you to check the details',
  AUDITING: 'Checking the claim',
  READY: 'Results are ready',
  FAILED: 'The documents could not be read',
}

export function Claims() {
  const session = useSession()
  const navigate = useNavigate()
  const signedIn = session.data === 'USER'
  const claims = useQuery({ queryKey: ['cases'], queryFn: listCases, enabled: signedIn })
  const create = useMutation({
    mutationFn: (title: string) => createCase(title),
    onSuccess: (created) => navigate(`/cases/${created.id}`),
  })
  if (session.isPending) return <main className="narrow"><p>Opening your claims…</p></main>
  if (!signedIn) return <Navigate to="/sign-in" replace />
  return (
    <main className="narrow">
      <h1>Your claims</h1>
      <form className="inline" onSubmit={(e) => { e.preventDefault(); create.mutate(String(new FormData(e.currentTarget).get('title'))) }}>
        <label>
          Name for a new claim
          <input name="title" required maxLength={100} placeholder="Mother’s knee surgery, 2026" />
        </label>
        <button className="primary" disabled={create.isPending}>Add claim</button>
      </form>
      {create.isError && <p role="alert" className="error">{create.error.message}</p>}
      {claims.isError && <p role="alert" className="error">{claims.error.message}</p>}
      {claims.data?.length === 0 && <p>No claims yet. You need three PDFs: the hospital bill, the policy and the insurer’s letter.</p>}
      {claims.data && claims.data.length > 0 && <ul className="claims">{claims.data.map((c) => <Row key={c.id} claim={c} />)}</ul>}
    </main>
  )
}

function Row({ claim }: { claim: CaseSummary }) {
  const client = useQueryClient()
  const [asking, setAsking] = useState(false)
  const remove = useMutation({
    mutationFn: () => deleteCase(claim.id),
    onSuccess: () => client.invalidateQueries({ queryKey: ['cases'] }),
  })
  return (
    <li>
      <div>
        <Link to={`/cases/${claim.id}`}>{claim.title}</Link>
        <span>{STATUS[claim.status]}</span>
        <small>Deleted automatically on {date(claim.expiresAt.slice(0, 10))}</small>
        {remove.isError && <span role="alert" className="error">{remove.error.message}</span>}
      </div>
      {asking ? (
        <div className="ask">
          <span>Delete the claim and its files?</span>
          <button className="link danger" onClick={() => remove.mutate()} disabled={remove.isPending}>Delete</button>
          <button className="link" onClick={() => setAsking(false)}>Keep</button>
        </div>
      ) : <button className="link" aria-label={`Delete ${claim.title}`} onClick={() => setAsking(true)}>Delete</button>}
    </li>
  )
}
