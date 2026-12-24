import { useMutation } from '@tanstack/react-query'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { saveClaim, startAudit, type CaseDetail, type Category, type Claim, type DocumentType, type Reason } from './api'
import { DocumentViewer, type View } from './DocumentViewer'
import { newCut, newItem, toClaim, toDraft, total, type Draft, type DraftClause, type DraftCut, type DraftItem } from './draft'
import { rupees } from './text'

const CATEGORIES: Record<Category, string> = {
  ROOM: 'Room', ICU: 'Intensive care', DOCTOR: 'Doctor or surgeon', NURSING: 'Nursing', OPERATION_THEATRE: 'Operation theatre',
  PHARMACY: 'Medicines', CONSUMABLES: 'Consumables', DIAGNOSTICS: 'Tests and scans', IMPLANT: 'Implant', OTHER: 'Other',
}
const REASONS: Record<Reason, string> = {
  ROOM_RENT_LIMIT: 'Room above the daily limit', PROPORTIONATE: 'Reduced in proportion to the room', OTHER: 'Another reason', NOT_STATED: 'No reason given',
}
const TREATED = (Object.keys(CATEGORIES) as Category[]).filter((c) => c !== 'ROOM' && c !== 'OTHER')

interface Props {
  detail: CaseDetail
  claim: Claim | null
  onStarted: () => Promise<unknown>
  onReplace: () => void
}

/** Every detail the result depends on, beside the documents it came from. */
export function ReviewForm({ detail, claim, onStarted, onReplace }: Props) {
  const { id } = detail.summary
  const [draft, setDraft] = useState(() => toDraft(claim))
  const [changed, setChanged] = useState(false)
  const [problems, setProblems] = useState<Record<string, string>>({})
  const [view, setView] = useState<View>({ type: 'BILL', page: 1 })
  const [phrase, setPhrase] = useState('')
  const form = useRef<HTMLFormElement>(null)

  const check = useMutation({
    mutationFn: async (ready: Claim<string>) => {
      await saveClaim(id, ready)
      setChanged(false)
      await startAudit(id)
    },
    onSuccess: onStarted,
  })

  useEffect(() => {
    if (!changed) return
    const warn = (event: BeforeUnloadEvent) => event.preventDefault()
    addEventListener('beforeunload', warn)
    return () => removeEventListener('beforeunload', warn)
  }, [changed])

  const count = Object.keys(problems).length
  useEffect(() => {
    if (count > 0) form.current?.querySelector<HTMLElement>('[aria-invalid=true]')?.focus()
    // Only after a failed check, not while the user is fixing things
  }, [problems, count])

  const change = (part: Partial<Draft>) => {
    setDraft((d) => ({ ...d, ...part }))
    setChanged(true)
  }
  const setItem = (itemId: string, part: Partial<DraftItem>) =>
    change({ items: draft.items.map((i) => (i.id === itemId ? { ...i, ...part } : i)) })
  const setCut = (cutId: string, part: Partial<DraftCut>) =>
    change({ cuts: draft.cuts.map((c) => (c.id === cutId ? { ...c, ...part } : c)) })
  const removeItem = (itemId: string) =>
    change({
      items: draft.items.filter((i) => i.id !== itemId),
      cuts: draft.cuts.map((c) => (c.itemId === itemId ? { ...c, itemId: '' } : c)),
    })

  /** Shows the document a field was read from, with the row marked. */
  const show = (type: DocumentType, wording = '') => {
    if (view.type !== type) setView({ type, page: 1 })
    setPhrase(wording)
  }
  const showClause = (clause: DraftClause) => {
    if (/^[1-9]\d*$/.test(clause.page)) setView({ type: 'POLICY', page: Number(clause.page) })
    else show('POLICY')
    setPhrase(clause.quote)
  }

  const notes = (...fields: string[]) => {
    const found = detail.reviewNotes.filter((n) => fields.includes(n.field))
    return found.length > 0 && <ul className="notes">{found.map((n, i) => <li key={i}>{n.message}</li>)}</ul>
  }
  /** Attributes shared by every input, tied to its problem if it has one. */
  const input = (field: string) => ({
    'aria-invalid': field in problems,
    'aria-describedby': field in problems ? `${field}-problem` : undefined,
  })
  const field = (name: string, label: string, control: ReactNode, className?: string) => (
    <div className={className}>
      <label>{label}{control}</label>
      {problems[name] && <small className="error" id={`${name}-problem`}>{problems[name]}</small>}
    </div>
  )

  const submit = () => {
    const result = toClaim(draft)
    setProblems(result.problems)
    if (Object.keys(result.problems).length === 0) check.mutate(result.claim)
  }
  const charged = total(draft.items.map((i) => i.amount))
  const cut = total(draft.cuts.map((c) => c.amount))

  const clauseFields = (name: 'roomClause' | 'cutClause') => {
    const clause = draft[name]
    const set = (part: Partial<DraftClause>) => change({ [name]: { ...clause, ...part } })
    const focus = () => showClause(clause)
    return (
      <div className="row clause">
        {field(`${name}/section`, 'Clause number', <input {...input(`${name}/section`)} value={clause.section} onFocus={focus} onChange={(e) => set({ section: e.target.value })} />)}
        {field(`${name}/page`, 'PDF page', <input {...input(`${name}/page`)} inputMode="numeric" value={clause.page} onFocus={focus} onChange={(e) => set({ page: e.target.value })} />)}
        {field(`${name}/quote`, 'Exact wording', <textarea {...input(`${name}/quote`)} rows={2} value={clause.quote} onFocus={focus} onChange={(e) => set({ quote: e.target.value })} />, 'wide')}
      </div>
    )
  }

  return (
    <main className="review">
      <section className="headline">
        <h1>Check the details</h1>
        <p>
          {claim
            ? 'Compare these with your documents. The result is only as right as these details.'
            : 'Type in the details from your documents. Start with the charges on the bill.'}
        </p>
        {notes('')}
        <button type="button" className="link" onClick={onReplace}>Replace a document</button>
      </section>

      <form ref={form} noValidate onSubmit={(e) => { e.preventDefault(); submit() }}>
        <section>
          <h2>Charges on the bill</h2>
          {notes('items', 'statedBillTotal')}
          {draft.items.map((item) => (
            <fieldset key={item.id} onFocus={() => show('BILL', item.description)}>
              <legend className="unseen">{item.description || 'New charge'}</legend>
              <div className="row">
                {field(`${item.id}/description`, 'Charge', <input {...input(`${item.id}/description`)} maxLength={200} value={item.description} onChange={(e) => setItem(item.id, { description: e.target.value })} />, 'wide')}
                {field(`${item.id}/category`, 'Type', <Select options={CATEGORIES} value={item.category} onChange={(category) => setItem(item.id, { category })} />)}
                {field(`${item.id}/date`, 'Date', <input type="date" value={item.date} onChange={(e) => setItem(item.id, { date: e.target.value })} />)}
                {item.category === 'ROOM' && field(`${item.id}/quantity`, 'Days', <input {...input(`${item.id}/quantity`)} inputMode="decimal" value={item.quantity} onChange={(e) => setItem(item.id, { quantity: e.target.value })} />)}
                {field(`${item.id}/amount`, 'Amount (₹)', <input {...input(`${item.id}/amount`)} inputMode="decimal" value={item.amount} onChange={(e) => setItem(item.id, { amount: e.target.value })} />)}
                <button type="button" className="link" aria-label={`Remove ${item.description || 'charge'}`} onClick={() => removeItem(item.id)}>Remove</button>
              </div>
              {notes(`items/${item.id}`)}
            </fieldset>
          ))}
          {problems.items && <p role="alert" className="error">{problems.items}</p>}
          <button type="button" className="link" onClick={() => change({ items: [...draft.items, newItem(draft.items)] })}>Add a charge</button>
          <div className="row" onFocus={() => show('BILL', 'Total')}>
            {field('billTotal', 'Total printed on the bill (₹)', <input {...input('billTotal')} inputMode="decimal" value={draft.billTotal} onChange={(e) => change({ billTotal: e.target.value })} />)}
            <p className="sum">Charges above add up to {rupees(charged)}</p>
          </div>
        </section>

        <section>
          <h2>What the insurer cut</h2>
          {notes('deductions')}
          {draft.cuts.length === 0 && <p>Nothing here yet. Add each amount the letter says was not paid.</p>}
          {draft.cuts.map((c) => {
            const name = draft.items.find((i) => i.id === c.itemId)?.description
            return (
              <fieldset key={c.id} onFocus={() => show('DECISION', c.reasonText || name)}>
                <legend className="unseen">Cut from {name || 'an unknown charge'}</legend>
                <div className="row">
                  {field(`${c.id}/item`, 'From which charge', (
                    <select value={c.itemId} onChange={(e) => setCut(c.id, { itemId: e.target.value })}>
                      <option value="">Not sure</option>
                      {draft.items.map((i) => <option key={i.id} value={i.id}>{i.description || 'New charge'}{i.amount && `, ₹${i.amount}`}</option>)}
                    </select>
                  ), 'wide')}
                  {field(`${c.id}/reason`, 'Reason given', <Select options={REASONS} value={c.reason} onChange={(reason) => setCut(c.id, { reason })} />)}
                  {field(`${c.id}/clause`, 'Clause given', <input value={c.clause} onChange={(e) => setCut(c.id, { clause: e.target.value })} />)}
                  {field(`${c.id}/amount`, 'Cut (₹)', <input {...input(`${c.id}/amount`)} inputMode="decimal" value={c.amount} onChange={(e) => setCut(c.id, { amount: e.target.value })} />)}
                  <button type="button" className="link" aria-label={`Remove cut from ${name || 'an unknown charge'}`} onClick={() => change({ cuts: draft.cuts.filter((x) => x.id !== c.id) })}>Remove</button>
                </div>
                {notes(`deductions/${c.id}`)}
              </fieldset>
            )
          })}
          <button type="button" className="link" onClick={() => change({ cuts: [...draft.cuts, newCut(draft.cuts)] })}>Add a cut</button>
          <p className="sum">Cuts add up to {rupees(cut)}</p>
        </section>

        <section>
          <h2>What the policy says</h2>
          {notes('policy', 'policy/roomRentCapPerDay')}
          <fieldset>
            <legend>Room rent</legend>
            <div className="row" onFocus={() => showClause(draft.roomClause)}>
              {field('roomCap', 'Most it covers per day (₹)', <input {...input('roomCap')} inputMode="decimal" value={draft.roomCap} onChange={(e) => change({ roomCap: e.target.value })} />)}
            </div>
            {clauseFields('roomClause')}
          </fieldset>
          <fieldset>
            <legend>When the room costs more than that</legend>
            {notes('policy/reducibleCategories')}
            <div className="row treatment" onFocus={() => showClause(draft.cutClause)}>
              {TREATED.map((c) => (
                <label key={c}>
                  {CATEGORIES[c]}
                  <select value={draft.treatment[c] ?? ''} onChange={(e) => {
                    const { [c]: _, ...rest } = draft.treatment
                    change({ treatment: e.target.value ? { ...rest, [c]: e.target.value as 'REDUCED' | 'PROTECTED' } : rest })
                  }}>
                    <option value="">Policy does not say</option>
                    <option value="REDUCED">May be reduced</option>
                    <option value="PROTECTED">Must not be reduced</option>
                  </select>
                </label>
              ))}
            </div>
            {clauseFields('cutClause')}
          </fieldset>
        </section>

        <div className="finish">
          {count > 0 && <p role="alert" className="error">{count === 1 ? '1 detail needs' : `${count} details need`} fixing before the claim can be checked.</p>}
          {check.isError && <p role="alert" className="error">{check.error.message}</p>}
          <button className="primary" disabled={check.isPending}>{check.isPending ? 'Checking the claim…' : 'Check this claim'}</button>
        </div>
      </form>

      <DocumentViewer detail={detail} view={view} phrases={phrase ? [phrase] : []} onView={(next) => { setView(next); if (next.type !== view.type) setPhrase('') }} />
    </main>
  )
}

function Select<T extends string>({ options, value, onChange }: { options: Record<T, string>; value: T; onChange: (value: T) => void }) {
  return (
    <select value={value} onChange={(e) => onChange(e.target.value as T)}>
      {(Object.keys(options) as T[]).map((key) => <option key={key} value={key}>{options[key]}</option>)}
    </select>
  )
}
