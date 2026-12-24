import { expect, test } from 'vitest'
import { currentRun, parseEvents, type CaseStatus } from './api'
import { fillBlanks, findPhrases, markHtml, openBlanks, readable, rupees } from './text'

test('formats amounts the Indian way', () => {
  expect(rupees(164000)).toBe('₹1,64,000')
  expect(rupees(99.5)).toBe('₹99.50')
  expect(readable('2 entries of 1200.00 on 2026-11-02; share is 62.50% of 5')).toBe(
    '2 entries of ₹1,200 on 2 Nov 2026; share is 62.50% of 5')
})

test('finds a clause that wraps over lines, ignoring punctuation', () => {
  const lines = ['4.2 Proportionate deduction does not', 'apply to pharmacy.', 'End']
  expect(findPhrases(lines, ['Proportionate deduction does NOT apply to  pharmacy'])).toEqual([[[4, 36]], [[0, 17]], []])
})

test('marks repeats but not parts of words', () => {
  expect(findPhrases(['CT scan', 'abstract scanner', 'CT scan'], ['CT scan', ''])).toEqual([[[0, 7]], [], [[0, 7]]])
})

test('text from a PDF can never become markup', () => {
  expect(markHtml('<img onerror=x> & more', [[16, 17], [0, 4]])).toBe(
    '<mark>&#60;img</mark> onerror=x&#62; <mark>&#38;</mark> more')
})

test('shows only the steps of the current run', () => {
  const run = (...statuses: CaseStatus[]) => currentRun(statuses.map((status, id) => ({ id, status, message: '' }))).map((e) => e.id)
  expect(run('PROCESSING', 'NEEDS_REVIEW', 'AUDITING')).toEqual([2])
  expect(run('PROCESSING', 'PROCESSING', 'NEEDS_REVIEW')).toEqual([0, 1, 2])
  expect(run()).toEqual([])
})

test('reads progress events that arrive in parts', () => {
  const first = parseEvents('id:1\nevent:progress\ndata:{"id":1,"status":"PROCESSING","message":"Reading"}\n\n:still working\n\nid:2\nda')
  expect(first.events).toEqual([{ id: 1, status: 'PROCESSING', message: 'Reading' }])
  expect(parseEvents(first.rest + 'ta:{"id":2,"message":"Done"}\n\n').events[0]?.message).toBe('Done')
})

test('fills every blank at once and leaves unanswered and unknown brackets', () => {
  const letter = '[Your name] wrote.\n[Policy number], CT scan [contrast]\n[Your name]'
  expect(openBlanks(letter, ['Your name', 'Policy number', 'Claim number'])).toEqual(['Your name', 'Policy number'])
  expect(fillBlanks(letter, { 'Your name': ' A $& B ', 'Policy number': '  ' }))
    .toBe('A $& B wrote.\n[Policy number], CT scan [contrast]\nA $& B')
})
