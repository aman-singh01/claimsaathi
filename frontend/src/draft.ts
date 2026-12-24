import type { Category, Claim, Clause, Reason } from './api'

/** The claim while it is being edited: everything is text, exactly as typed. */
export interface Draft {
  billTotal: string
  items: DraftItem[]
  cuts: DraftCut[]
  roomCap: string
  roomClause: DraftClause
  /** Charges missing here are ones the policy does not mention. */
  treatment: Partial<Record<Category, 'REDUCED' | 'PROTECTED'>>
  cutClause: DraftClause
}
export interface DraftItem {
  id: string
  category: Category
  description: string
  date: string
  quantity: string
  amount: string
}
export interface DraftCut {
  id: string
  itemId: string
  amount: string
  reason: Reason
  reasonText: string
  clause: string
}
export interface DraftClause {
  section: string
  page: string
  quote: string
}

const text = (value: string | number | null | undefined) => (value == null ? '' : String(value))
const clauseText = (c: Clause | null | undefined): DraftClause => ({ section: text(c?.section), page: text(c?.page), quote: text(c?.quote) })

/** An id that no row uses yet. */
export function nextId(prefix: string, rows: { id: string }[]) {
  let n = rows.length + 1
  while (rows.some((row) => row.id === `${prefix}-${n}`)) n++
  return `${prefix}-${n}`
}

export const newItem = (items: DraftItem[]): DraftItem =>
  ({ id: nextId('item', items), category: 'OTHER', description: '', date: '', quantity: '', amount: '' })
export const newCut = (cuts: DraftCut[]): DraftCut =>
  ({ id: nextId('cut', cuts), itemId: '', amount: '', reason: 'NOT_STATED', reasonText: '', clause: '' })

export function toDraft(claim: Claim | null): Draft {
  return {
    billTotal: text(claim?.statedBillTotal),
    items: claim?.items.map((i) => ({
      id: i.id, category: i.category, description: i.description, date: text(i.serviceDate), quantity: text(i.quantity), amount: text(i.amount),
    })) ?? [newItem([])],
    cuts: claim?.deductions.map((d) => ({
      id: d.id, itemId: text(d.billItemId), amount: text(d.amount), reason: d.reason, reasonText: text(d.reasonText), clause: text(d.citedClause),
    })) ?? [],
    roomCap: text(claim?.policy.roomRentCapPerDay),
    roomClause: clauseText(claim?.policy.roomRentClause),
    treatment: Object.fromEntries([
      ...(claim?.policy.reducibleCategories ?? []).map((c) => [c, 'REDUCED']),
      ...(claim?.policy.protectedCategories ?? []).map((c) => [c, 'PROTECTED']),
    ]),
    cutClause: clauseText(claim?.policy.proportionateClause),
  }
}

/** "₹1,64,000.50" becomes "164000.50"; null when it is not an amount. */
export function amount(typed: string, decimals = 2): string | null {
  const plain = typed.replace(/[₹,\s]/g, '')
  return new RegExp(`^\\d{1,10}(\\.\\d{1,${decimals}})?$`).test(plain) ? plain : null
}

/** Adds valid amounts in whole paise, so the running total shown is exact. */
export const total = (typed: string[]) =>
  typed.reduce((sum, value) => sum + Math.round(Number(amount(value) ?? 0) * 100), 0) / 100

/** Problems by field, such as "item-2/amount". The claim may be sent only when there are none. */
export function toClaim(draft: Draft): { claim: Claim<string>; problems: Record<string, string> } {
  const problems: Record<string, string> = {}
  const needAmount = (field: string, typed: string) => {
    const value = amount(typed)
    if (value === null) problems[field] = typed.trim() ? 'Enter an amount such as 12,500' : 'Enter an amount'
    return value ?? ''
  }
  const optionalAmount = (field: string, typed: string) => (typed.trim() ? needAmount(field, typed) : null)
  const clause = (field: string, c: DraftClause): Clause | null => {
    if (!c.section.trim() && !c.page.trim() && !c.quote.trim()) return null
    if (!c.section.trim()) problems[`${field}/section`] = 'Enter the clause number'
    if (!/^[1-9]\d{0,4}$/.test(c.page.trim())) problems[`${field}/page`] = 'Enter the page number'
    if (!c.quote.trim()) problems[`${field}/quote`] = 'Copy the wording from the policy'
    return { section: c.section.trim(), page: Number(c.page), quote: c.quote.trim() }
  }
  const treated = (kind: 'REDUCED' | 'PROTECTED') =>
    (Object.keys(draft.treatment) as Category[]).filter((c) => draft.treatment[c] === kind)

  if (draft.items.length === 0) problems.items = 'Add at least one charge'
  const items = draft.items.map((item) => {
    if (!item.description.trim()) problems[`${item.id}/description`] = 'Enter what the charge is for'
    const quantity = item.quantity.trim() ? amount(item.quantity, 3) : null
    if (item.quantity.trim() && !Number(quantity)) problems[`${item.id}/quantity`] = 'Enter a number above zero'
    return {
      id: item.id, category: item.category, description: item.description.trim(), serviceDate: item.date || null, quantity,
      amount: needAmount(`${item.id}/amount`, item.amount),
    }
  })
  const deductions = draft.cuts.map((cut) => ({
    id: cut.id, billItemId: cut.itemId || null, amount: needAmount(`${cut.id}/amount`, cut.amount), reason: cut.reason,
    reasonText: cut.reasonText.trim() || null, citedClause: cut.clause.trim() || null,
  }))
  for (const item of draft.items) {
    const cuts = draft.cuts.filter((c) => c.itemId === item.id)
    const last = cuts.at(-1)
    if (last && !problems[`${item.id}/amount`] && !problems[`${last.id}/amount`] && total(cuts.map((c) => c.amount)) > total([item.amount])) {
      problems[`${last.id}/amount`] = 'More was cut than this charge was billed'
    }
  }
  const claim: Claim<string> = {
    statedBillTotal: optionalAmount('billTotal', draft.billTotal),
    items,
    deductions,
    policy: {
      roomRentCapPerDay: optionalAmount('roomCap', draft.roomCap),
      roomRentClause: clause('roomClause', draft.roomClause),
      reducibleCategories: treated('REDUCED'),
      protectedCategories: treated('PROTECTED'),
      proportionateClause: clause('cutClause', draft.cutClause),
    },
  }
  return { claim, problems }
}
