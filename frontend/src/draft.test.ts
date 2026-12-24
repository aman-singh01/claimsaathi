import { expect, test } from 'vitest'
import type { Claim } from './api'
import { amount, newCut, newItem, nextId, toClaim, toDraft, total } from './draft'

const claim: Claim = {
  statedBillTotal: 32500.5,
  items: [
    { id: 'item-1', category: 'ROOM', description: 'Room', serviceDate: '2026-11-02', quantity: 4, amount: 32000 },
    { id: 'item-2', category: 'PHARMACY', description: 'Medicines', serviceDate: null, quantity: null, amount: 500.5 },
  ],
  deductions: [{ id: 'cut-1', billItemId: 'item-1', amount: 12000, reason: 'ROOM_RENT_LIMIT', reasonText: 'Limit', citedClause: '4.1' }],
  policy: {
    roomRentCapPerDay: 5000, roomRentClause: { section: '4.1', page: 2, quote: 'Up to Rs. 5,000' },
    reducibleCategories: ['DOCTOR'], protectedCategories: ['PHARMACY', 'IMPLANT'], proportionateClause: null,
  },
}

test('an unchanged claim comes back the same', () => {
  const { claim: saved, problems } = toClaim(toDraft(claim))
  expect(problems).toEqual({})
  expect(saved.items.map((i) => i.amount)).toEqual(['32000', '500.5'])
  expect(JSON.parse(JSON.stringify(saved), (_, v) => (typeof v === 'string' && amount(v) && v !== '4.1' ? Number(v) : v))).toEqual(claim)
})

test('accepts amounts as people type them', () => {
  expect(amount(' ₹1,64,000.50 ')).toBe('164000.50')
  for (const bad of ['', '-5', '1.234', '1e9', 'abc', '12345678901']) expect(amount(bad)).toBeNull()
  expect(total(['0.1', '0.2', 'x'])).toBe(0.3)
})

test('an empty form says what is missing', () => {
  const draft = toDraft(null)
  expect(Object.keys(toClaim(draft).problems)).toEqual(['item-1/description', 'item-1/amount'])
  expect(toClaim({ ...draft, items: [] }).problems.items).toBeTruthy()
})

test('finds cuts above the charge, half-filled clauses and zero days', () => {
  const draft = toDraft(claim)
  draft.cuts.push({ ...newCut(draft.cuts), itemId: 'item-1', amount: '20,001' })
  draft.cutClause.quote = 'Does not apply'
  draft.items[0]!.quantity = '0'
  expect(Object.keys(toClaim(draft).problems).sort()).toEqual(['cut-2/amount', 'cutClause/page', 'cutClause/section', 'item-1/quantity'])
})

test('new rows never reuse an id', () => {
  expect(nextId('item', [{ id: 'item-2' }])).toBe('item-3')
  expect(newItem([newItem([])]).id).toBe('item-2')
})
