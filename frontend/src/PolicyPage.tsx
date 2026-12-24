import { useMutation, useQuery } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { Link, useParams } from 'react-router'
import { explainPolicy, getCase, searchPolicy, type CaseDetail, type PolicyMatch } from './api'
import { DocumentViewer, type View } from './DocumentViewer'

const EXAMPLES = [
  'What is the maximum room rent per day?',
  'Can medicines be cut because of the room?',
  'How long must I wait for an illness I already had?',
  'How do I complain about a decision?',
]

export function PolicyPage() {
  const id = useParams().id!
  const detail = useQuery({ queryKey: ['case', id], queryFn: () => getCase(id) })
  if (detail.data) return <Questions key={id} detail={detail.data} />
  if (!detail.isError) return <main className="narrow"><p>Opening the policy…</p></main>
  return (
    <main className="narrow">
      <h1>The policy is not available</h1>
      <p>{detail.error.message}</p>
      <Link to="/">Go to the start page</Link>
    </main>
  )
}

const name = (clause: PolicyMatch) => (clause.section ? `Clause ${clause.section}` : 'Policy text')

function Questions({ detail }: { detail: CaseDetail }) {
  const { id } = detail.summary
  const [question, setQuestion] = useState('')
  const [selected, setSelected] = useState<PolicyMatch>()
  const [view, setView] = useState<View>({ type: 'POLICY', page: 1 })
  const viewer = useRef<HTMLElement>(null)
  const explain = useMutation({ mutationFn: (asked: string) => explainPolicy(id, asked) })
  const search = useMutation({
    mutationFn: (asked: string) => searchPolicy(id, asked),
    onSuccess: (found) => show(found.clauses[0]),
  })

  const show = (clause: PolicyMatch | undefined) => {
    setSelected(clause)
    if (clause) setView({ type: 'POLICY', page: clause.page })
  }
  const ask = (asked: string) => {
    setQuestion(asked)
    explain.reset()
    search.mutate(asked)
  }
  const pick = (clause: PolicyMatch) => {
    show(clause)
    // On a narrow screen the document sits below the list
    if (matchMedia('(max-width: 60rem)').matches) viewer.current?.scrollIntoView({ block: 'start' })
  }
  const found = search.data
  // An answer that arrives after the next question was asked must not appear under it
  const explained = explain.variables === search.variables ? explain : undefined

  return (
    <main className="asking">
      <section className="headline">
        <h1>Ask about the policy</h1>
        <p>You get the policy’s own words, with the clause and page.</p>
        <Link className="link" to={`/cases/${id}`}>Back to the claim</Link>
      </section>

      <section className="writing">
        <form className="inline" onSubmit={(event) => { event.preventDefault(); ask(question) }}>
          <label>
            Your question
            <input value={question} onChange={(event) => setQuestion(event.target.value)} required maxLength={300} pattern=".*\S.*" />
          </label>
          <button className="primary" disabled={search.isPending}>Find clauses</button>
        </form>
        {search.isIdle && (
          <div className="examples">
            <h2>For example</h2>
            {EXAMPLES.map((example) => <button key={example} className="link" onClick={() => ask(example)}>{example}</button>)}
          </div>
        )}
        {search.isPending && <p role="status">Searching the policy…</p>}
        {search.isError && <p role="alert" className="error">{search.error.message}</p>}

        {found && (
          <>
            {found.canExplain && (
              <div className="sheet answer" aria-live="polite">
                {!explained || explained.isIdle ? (
                  <button className="link" onClick={() => explain.mutate(search.variables!)}>Explain in plain words with AI</button>
                ) : explained.isPending ? (
                  <p>The AI is reading these clauses. This can take a minute or two.</p>
                ) : explained.isError ? (
                  <>
                    <p className="error">{explained.error.message}</p>
                    <button className="link" onClick={() => explain.mutate(search.variables!)}>Try again</button>
                  </>
                ) : explained.data?.outcome === 'ANSWERED' ? (
                  <>
                    <p>{explained.data.answer}</p>
                    <p className="quiet">Written by AI from {explained.data.clauses.map((c) => `${name(c).toLowerCase()} on page ${c.page}`).join(' and ')}. Check it against the marked text.</p>
                  </>
                ) : explained.data?.outcome === 'NOT_IN_POLICY' ? (
                  <p>The AI found no answer in these clauses. Try other words, or ask the insurer.</p>
                ) : (
                  <p>The AI’s answer did not match the policy text, so it is not shown. Read the clauses below.</p>
                )}
              </div>
            )}
            <div className="findings">
              <h2>{found.clear ? 'Best matching clauses' : 'No clause clearly matches'}</h2>
              {!found.clear && <p>These are the closest ones. The policy may not cover your question, or may use other words.</p>}
              <ul>
                {found.clauses.map((clause, i) => (
                  <li key={i}>
                    <button className="finding" aria-pressed={clause === selected} onClick={() => pick(clause)}>
                      <span className="title">{name(clause)}{clause.heading && `: ${clause.heading}`}</span>
                      <span className="why">{clause.text}</span>
                      <span className="who">Page {clause.page}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          </>
        )}
      </section>

      <DocumentViewer ref={viewer} detail={detail} view={view} onView={setView}
        phrases={view.type === 'POLICY' && selected ? [selected.text] : []} />
    </main>
  )
}
