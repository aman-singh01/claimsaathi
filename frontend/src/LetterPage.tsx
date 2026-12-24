import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router'
import {
  discardLetter, getCase, getLetter, getLetterPdf, getReport, saveLetter, type CaseDetail, type Letter, type Report,
} from './api'
import { DocumentViewer, type View } from './DocumentViewer'
import { fillBlanks, openBlanks } from './text'

const SAVE_AFTER_MS = 1000

export function LetterPage() {
  const id = useParams().id!
  const detail = useQuery({ queryKey: ['case', id], queryFn: () => getCase(id) })
  const report = useQuery({ queryKey: ['report', id], queryFn: () => getReport(id) })
  // Always asked again: the results may have changed since the letter was last open
  const letter = useQuery({ queryKey: ['letter', id], queryFn: () => getLetter(id), gcTime: 0 })
  // A failed refresh in the background must not take the open letter away
  const error = [detail, report, letter].find((query) => query.isError && !query.data)?.error
  if (error) {
    return (
      <main className="narrow">
        <h1>The letter is not available</h1>
        <p>{error.message}</p>
        <Link to={`/cases/${id}`}>Go to the claim</Link>
      </main>
    )
  }
  if (!detail.data || !report.data || !letter.data) return <main className="narrow"><p>Writing the letter…</p></main>
  return <LetterEditor detail={detail.data} report={report.data} letter={letter.data} />
}

function LetterEditor({ detail, report, letter }: { detail: CaseDetail; report: Report; letter: Letter }) {
  const { id } = detail.summary
  const client = useQueryClient()
  const editor = useRef<HTMLTextAreaElement>(null)
  const [text, setText] = useState(letter.content)
  const [changed, setChanged] = useState(letter.saved)
  const [outdated, setOutdated] = useState(letter.outdated)
  const [basis, setBasis] = useState(letter.basis)
  const [asking, setAsking] = useState(false)
  const [copied, setCopied] = useState(false)

  const clauses = report.findings.filter((f) => f.raiseWith === 'INSURER' && f.status === 'LIKELY_ISSUE' && f.clause).map((f) => f.clause!)
  const [view, setView] = useState<View>({ type: 'POLICY', page: clauses[0]?.page ?? 1 })

  // One at a time and in order, so an older version can never replace a newer one
  const scope = { id: `letter-${id}` }
  const save = useMutation({ mutationFn: (content: string) => saveLetter(id, content, basis), scope })
  const discard = useMutation({
    mutationFn: async () => {
      await discardLetter(id)
      return getLetter(id)
    },
    scope,
    onSuccess: (fresh) => {
      client.setQueryData(['letter', id], fresh)
      setText(fresh.content)
      setBasis(fresh.basis)
      setOutdated(fresh.outdated)
      setChanged(false)
      setAsking(false)
      save.reset()
    },
  })
  const download = useMutation({
    mutationFn: async () => {
      // Saved first, because the server makes the PDF from the saved letter
      await saveNow()
      const url = URL.createObjectURL(await getLetterPdf(id))
      const link = document.createElement('a')
      link.href = url
      link.download = 'letter-to-insurer.pdf'
      link.click()
      setTimeout(() => URL.revokeObjectURL(url), 60_000)
    },
  })

  const unsaved = useRef<string | null>(null)
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined)
  const saveNow = async () => {
    clearTimeout(timer.current)
    const content = unsaved.current ?? (save.isError ? text : null)
    unsaved.current = null
    if (content?.trim()) await save.mutateAsync(content)
  }
  const edit = (next: string) => {
    setText(next)
    setChanged(true)
    setCopied(false)
    unsaved.current = next
    clearTimeout(timer.current)
    timer.current = setTimeout(() => void saveNow().catch(() => {}), SAVE_AFTER_MS)
  }

  const latest = useRef({ saveNow, busy: false })
  useEffect(() => {
    latest.current = { saveNow, busy: save.isPending || save.isError }
  })
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => {
      if (unsaved.current !== null || latest.current.busy) event.preventDefault()
    }
    addEventListener('beforeunload', warn)
    return () => {
      removeEventListener('beforeunload', warn)
      // Leaving for another page of the site: save what the timer has not saved yet
      if (unsaved.current !== null) void latest.current.saveNow().catch(() => {})
    }
  }, [])

  const blanks = openBlanks(text, letter.blanks)
  const empty = !text.trim()
  const status = empty ? 'The letter is empty.'
    : save.isPending || unsaved.current !== null ? 'Saving…'
    : changed ? 'All changes are saved.' : 'Changes are saved as you type.'

  return (
    <main className="letter">
      <section className="headline">
        <h1>Your letter to the insurer</h1>
        <p>It uses only the amounts and policy wording from your results. Read it, change anything you like, then download it and send it yourself.</p>
        <Link className="link" to={`/cases/${id}`}>Back to the results</Link>
      </section>

      <section className="writing">
        {outdated && (
          <div className="notes" role="status">
            <p>The results have changed since this letter was written, so its amounts may be wrong. To get a new one, use “Start again from the results” below the letter.</p>
          </div>
        )}
        {blanks.length > 0 && (
          <form className="blanks" onSubmit={(event) => {
            event.preventDefault()
            const answers = Object.fromEntries([...new FormData(event.currentTarget)].map(([name, value]) => [name, String(value)]))
            const next = fillBlanks(text, answers)
            if (next === text) return
            edit(next)
            editor.current?.focus({ preventScroll: true })
          }}>
            <h2>Fill in your details</h2>
            <div className="row">
              {blanks.map((blank) => <label key={blank}>{blank}<input name={blank} maxLength={300} /></label>)}
            </div>
            <button className="primary">Put them in the letter</button>
          </form>
        )}
        <div>
          <label htmlFor="letter-text" className="unseen">Letter</label>
          <textarea id="letter-text" ref={editor} rows={30} maxLength={50_000} value={text} onChange={(e) => edit(e.target.value)}
            disabled={discard.isPending} />
        </div>
        {save.isError
          ? (
            <p role="alert" className="error">
              Your last changes are not saved. {save.error.message}{' '}
              <button className="link" onClick={() => void saveNow().catch(() => {})}>Save again</button>
            </p>
          )
          : <p className="quiet" role="status">{status}</p>}
        {blanks.length > 0 && <p>Still to fill in: {blanks.join(', ')}.</p>}
        <div className="choices">
          <button className="primary" onClick={() => download.mutate()} disabled={download.isPending || empty}>
            {download.isPending ? 'Making the PDF…' : 'Download as PDF'}
          </button>
          <button className="link" disabled={empty} onClick={() => void navigator.clipboard.writeText(text).then(() => setCopied(true), () => editor.current?.select())}>
            {copied ? 'Text copied' : 'Copy the text'}
          </button>
          {changed && !asking && <button className="link" onClick={() => setAsking(true)}>Start again from the results</button>}
        </div>
        {asking && (
          <div className="choices">
            <span>Replace this letter with a new one? Your changes will be lost.</span>
            <button className="link danger" disabled={discard.isPending} onClick={() => {
              clearTimeout(timer.current)
              unsaved.current = null
              discard.mutate()
            }}>Replace</button>
            <button className="link" onClick={() => setAsking(false)}>Keep my letter</button>
          </div>
        )}
        {download.isError && !save.isError && <p role="alert" className="error">{download.error.message}</p>}
        {discard.isError && <p role="alert" className="error">{discard.error.message}</p>}
        <p className="quiet">This letter is not legal advice. Check the marked clause in your policy before you send it.</p>
      </section>

      <DocumentViewer detail={detail} view={view} onView={setView}
        phrases={view.type === 'POLICY' ? clauses.map((c) => c.quote) : []} />
    </main>
  )
}
