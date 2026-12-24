import { useQuery } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { Link } from 'react-router'
import { getClaim, getReport, type CaseDetail, type Claim, type Finding, type Report } from './api'
import { BillTable } from './BillTable'
import { DocumentViewer, type View } from './DocumentViewer'
import { readable, rupees } from './text'

export function Results({ detail, onEdit }: { detail: CaseDetail; onEdit: () => void }) {
  const { id } = detail.summary
  const report = useQuery({ queryKey: ['report', id], queryFn: () => getReport(id) })
  const claim = useQuery({ queryKey: ['claim', id], queryFn: () => getClaim(id) })
  if (report.isError || claim.isError) {
    return (
      <main className="narrow">
        <h1>The results could not be loaded</h1>
        <p>{(report.error ?? claim.error)?.message}</p>
        <button onClick={() => { void report.refetch(); void claim.refetch() }}>Try again</button>
      </main>
    )
  }
  if (!report.data || !claim.data) return <main className="narrow"><p>Loading the results…</p></main>
  return <ResultsView detail={detail} report={report.data} claim={claim.data} onEdit={onEdit} />
}

const viewFor = (finding: Finding | undefined): View =>
  finding?.clause ? { type: 'POLICY', page: finding.clause.page } : { type: finding ? 'BILL' : 'POLICY', page: 1 }

interface Props {
  detail: CaseDetail
  report: Report
  claim: Claim
  onEdit: () => void
}

function ResultsView({ detail, report, claim, onEdit }: Props) {
  const open = report.findings.filter((f) => f.status !== 'LOOKS_CORRECT')
    .sort((a, b) => Number(b.raiseWith === 'INSURER') - Number(a.raiseWith === 'INSURER') || b.amount - a.amount)
  const passed = report.findings.filter((f) => f.status === 'LOOKS_CORRECT')
  const unsure = report.disputed === 0 && open.some((f) => f.status === 'NEEDS_INFO' && f.raiseWith === 'INSURER')
  const [selected, setSelected] = useState<Finding | undefined>(open[0] ?? passed.find((f) => f.clause))
  const [view, setView] = useState<View>(viewFor(selected))
  const viewer = useRef<HTMLElement>(null)

  const select = (finding: Finding) => {
    setSelected(finding)
    setView(viewFor(finding))
    // On a narrow screen the document sits below the list
    if (matchMedia('(max-width: 60rem)').matches) viewer.current?.scrollIntoView({ block: 'start' })
  }
  const marked = new Set(selected?.billItemIds)
  const phrases = view.type === 'POLICY'
    ? (selected?.clause ? [selected.clause.quote] : [])
    : [...new Set(claim.items.filter((i) => marked.has(i.id)).map((i) => i.description))]

  return (
    <main className="results">
      <section className="headline">
        <h1>
          {report.disputed > 0
            ? `The insurer probably cut ${rupees(report.disputed)} too much`
            : unsure ? 'This claim could not be fully checked' : 'No wrongly cut amount was found'}
        </h1>
        <p>
          It paid {rupees(report.paid)} of the {rupees(report.billed)} bill.
          {report.disputed > 0 && ` By the policy’s own rules, it should have paid ${rupees(report.expected)}.`}
          {unsure && ' Some details are missing. Add them, or ask the insurer.'}
        </p>
        <Split report={report} />
        <div className="choices">
          {open.some((f) => f.raiseWith === 'INSURER') && <Link className="primary" to="letter">Write to the insurer</Link>}
          <Link to="policy">Ask about the policy</Link>
        </div>
      </section>

      <section className="findings">
        <h2>{open.length > 0 ? 'What to question' : 'What was checked'}</h2>
        <ul>{open.map((f, i) => <FindingRow key={i} finding={f} pressed={f === selected} onSelect={select} />)}</ul>
        {passed.length > 0 && (
          <details open={open.length === 0}>
            <summary>{passed.length === 1 ? '1 check found no problem' : `${passed.length} checks found no problem`}</summary>
            <ul>{passed.map((f, i) => <FindingRow key={i} finding={f} pressed={f === selected} onSelect={select} />)}</ul>
          </details>
        )}
      </section>

      <DocumentViewer ref={viewer} detail={detail} view={view} phrases={phrases}
        onView={(next) => setView(next.type === 'POLICY' && view.type !== 'POLICY' && selected?.clause ? viewFor(selected) : next)} />

      <section className="sheet billing">
        <BillTable claim={claim} marked={marked} />
        <button className="link pad" onClick={onEdit}>Correct the claim details</button>
      </section>
      <p className="quiet disclaimer">
        This is an automatic reading of the policy wording, not legal advice. Check the marked clause before you write to the insurer.
      </p>
    </main>
  )
}

function FindingRow({ finding, pressed, onSelect }: { finding: Finding; pressed: boolean; onSelect: (f: Finding) => void }) {
  const party = finding.raiseWith === 'INSURER' ? 'insurer' : 'hospital'
  return (
    <li>
      <button className="finding" aria-pressed={pressed} onClick={() => onSelect(finding)}>
        <span className="title">{finding.title}</span>
        {finding.amount > 0 && <span className="amount">{rupees(finding.amount)}</span>}
        <span className="why">{readable(finding.calculation)}</span>
        {finding.status !== 'LOOKS_CORRECT' && <span className="who">Ask the {party}</span>}
        {finding.clause && <span className="who">Policy clause {finding.clause.section}, page {finding.clause.page}</span>}
      </button>
    </li>
  )
}

/** The whole bill as one strip: paid, fairly cut, and wrongly cut. */
function Split({ report }: { report: Report }) {
  const parts = [
    { name: 'paid', label: 'Paid', amount: report.paid },
    { name: 'fair', label: report.disputed > 0 ? 'Other cuts' : 'Cut', amount: report.deducted - report.disputed },
    { name: 'wrong', label: 'Probably wrong cuts', amount: report.disputed },
  ].filter((part) => part.amount > 0)
  return (
    <ul className="split">
      {parts.map((part) => (
        <li key={part.name} className={part.name} style={{ flexGrow: part.amount }}>
          <span>{part.label}</span> <strong>{rupees(part.amount)}</strong>
        </li>
      ))}
    </ul>
  )
}
