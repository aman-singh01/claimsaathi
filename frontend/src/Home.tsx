import { useMutation, useQuery } from '@tanstack/react-query'
import { Link, useNavigate } from 'react-router'
import { sampleClaim, sampleReport, startSample } from './api'
import { BillTable } from './BillTable'
import { useSession, useSettings, useSwitchUser } from './session'
import { rupees } from './text'

export function Home() {
  const navigate = useNavigate()
  const session = useSession()
  const settings = useSettings()
  const switchUser = useSwitchUser()
  const start = useMutation({
    mutationFn: startSample,
    onSuccess: async (id) => {
      await switchUser()
      navigate(`/cases/${id}`, { state: { sample: true } })
    },
  })
  const claim = useQuery({ queryKey: ['sample-claim'], queryFn: sampleClaim })
  const report = useQuery({ queryKey: ['sample-report'], queryFn: sampleReport })
  const wrong = report.data?.findings.find((f) => f.status === 'LIKELY_ISSUE' && f.raiseWith === 'INSURER')

  return (
    <main className="home">
      <section>
        <h1>Did your health insurer cut too much?</h1>
        <p>
          ClaimSaathi compares the hospital bill, the policy and the insurer&rsquo;s letter. It finds cuts the policy does
          not allow and shows you the clause that says so.
        </p>
        {session.data === 'USER' ? (
          // Opening the sample would replace the user's own session
          <Link className="primary" to="/claims">Check your claim</Link>
        ) : (
          <div className="choices">
            <button className="primary" onClick={() => start.mutate()} disabled={start.isPending}>
              {start.isPending ? 'Opening the sample claim…' : 'Check a sample claim'}
            </button>
            {settings.data?.uploadsEnabled && <Link to="/sign-in">Check your own claim</Link>}
          </div>
        )}
        {start.isError && <p role="alert" className="error">{start.error.message}</p>}
        <p className="quiet">The sample needs no sign-up. Its hospital, patient and policy are invented.</p>
        {settings.data?.uploadsEnabled === false && (
          <p className="quiet">
            This public demo accepts no real documents. The details of the sample claim were saved in advance, because the AI
            that reads documents runs only on your own computer. The checks, policy search and letter run live here.
          </p>
        )}
      </section>
      <section className="sheet" aria-live="polite">
        {claim.data && report.data && wrong ? (
          <>
            <BillTable claim={claim.data} marked={new Set(wrong.billItemIds)} />
            <p className="verdict">The marked charges were protected by the policy. {rupees(report.data.disputed)} was cut from them anyway.</p>
          </>
        ) : (
          <p className="quiet">{claim.isError || report.isError ? 'The sample bill could not be loaded.' : 'Loading the sample bill…'}</p>
        )}
      </section>
    </main>
  )
}
