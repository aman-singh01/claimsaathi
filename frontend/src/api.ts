export type CaseStatus = 'DRAFT' | 'PROCESSING' | 'NEEDS_REVIEW' | 'AUDITING' | 'READY' | 'FAILED'
export type DocumentType = 'BILL' | 'POLICY' | 'DECISION'
/** The API sends amounts as numbers. The rules on the server do every calculation that matters. */
export type Amount = number
export type Category =
  | 'ROOM' | 'ICU' | 'DOCTOR' | 'NURSING' | 'OPERATION_THEATRE' | 'PHARMACY' | 'CONSUMABLES' | 'DIAGNOSTICS' | 'IMPLANT' | 'OTHER'
export type Reason = 'ROOM_RENT_LIMIT' | 'PROPORTIONATE' | 'OTHER' | 'NOT_STATED'

export interface CaseSummary {
  id: string
  title: string
  status: CaseStatus
  failureReason: string | null
  createdAt: string
  expiresAt: string
}
export interface ReviewNote {
  field: string
  message: string
}

export interface CaseDetail {
  summary: CaseSummary
  documents: { id: string; type: DocumentType; fileName: string; scanned: boolean }[]
  reviewNotes: ReviewNote[]
}
export interface Clause {
  section: string
  page: number
  quote: string
}
/** Amounts typed by the user are sent as text, so no digit is lost on the way. */
export interface Claim<A = Amount> {
  statedBillTotal: A | null
  items: { id: string; category: Category; description: string; serviceDate: string | null; quantity: A | null; amount: A }[]
  deductions: {
    id: string
    billItemId: string | null
    amount: A
    reason: Reason
    reasonText: string | null
    citedClause: string | null
  }[]
  policy: {
    roomRentCapPerDay: A | null
    roomRentClause: Clause | null
    reducibleCategories: Category[]
    protectedCategories: Category[]
    proportionateClause: Clause | null
  }
}
export interface Finding {
  ruleCode: string
  status: 'LIKELY_ISSUE' | 'NEEDS_INFO' | 'LOOKS_CORRECT'
  raiseWith: 'INSURER' | 'HOSPITAL'
  amount: Amount
  title: string
  calculation: string
  clause: Clause | null
  billItemIds: string[]
}
export interface Report {
  billed: Amount
  deducted: Amount
  paid: Amount
  disputed: Amount
  expected: Amount
  findings: Finding[]
}
export interface Letter {
  content: string
  /** Identifies the results the letter was written from. Sent back when saving. */
  basis: string
  saved: boolean
  outdated: boolean
  blanks: string[]
}
export interface PolicyMatch {
  page: number
  section: string | null
  heading: string
  text: string
}
export interface PolicyMatches {
  clauses: PolicyMatch[]
  /** False when no clause seems to be about the question. */
  clear: boolean
  canExplain: boolean
}
/** Where the words of a scanned page stand, as fractions of the page shown with this rotation. */
export interface Scan {
  rotation: number
  words: { text: string; x: number; y: number; w: number; h: number }[]
}
export interface Explanation {
  outcome: 'ANSWERED' | 'NOT_IN_POLICY' | 'NOT_RELIABLE'
  answer: string | null
  clauses: PolicyMatch[]
}
export interface ProgressEvent {
  id: number
  status: CaseStatus
  message: string
}

export const isBusy = (status: CaseStatus) => status === 'PROCESSING' || status === 'AUDITING'

/** The steps of the current run: a claim that is read or checked again keeps its earlier ones on the server. */
export function currentRun(events: ProgressEvent[]) {
  const previousEnd = events.slice(0, -1).findLastIndex((event) => !isBusy(event.status))
  return events.slice(previousEnd + 1)
}

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

// Kept in memory only. After a reload, the sign-in cookie is exchanged for a new one.
let accessToken: string | null = null
// Remembers that there may be a cookie, so first-time visitors do not trigger a failing request
const HINT = 'claimsaathi-session'

function signedIn(token: string) {
  accessToken = token
  localStorage.setItem(HINT, '1')
}

/** One at a time across tabs: each refresh cookie works once, and reusing one ends the session. */
async function refresh(rejected: string | null) {
  await navigator.locks.request('claimsaathi-refresh', async () => {
    if (accessToken !== rejected) return
    const response = await fetch('/api/auth/refresh', { method: 'POST' })
    accessToken = response.ok ? (await response.json()).accessToken : null
    if (response.status === 401) localStorage.removeItem(HINT)
  })
}

async function call(path: string, init: RequestInit = {}): Promise<Response> {
  const send = () => {
    const headers = new Headers(init.headers)
    if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`)
    return fetch(`/api${path}`, { ...init, headers }).catch((error) => {
      if (init.signal?.aborted) throw error
      throw new ApiError(503, 'The server could not be reached. Check your connection.')
    })
  }
  if (!accessToken) await refresh(null)
  const used = accessToken
  let response = await send()
  if (response.status === 401 && used) {
    await refresh(used)
    response = await send()
  }
  if (!response.ok) throw await toError(response)
  return response
}

async function toError(response: Response) {
  const problem = await response.json().catch(() => null)
  return new ApiError(response.status, problem?.detail ?? 'The server could not answer. Try again in a minute.')
}

const json = async <T>(response: Promise<Response>): Promise<T> => (await response).json()

/** Who is using the site: null for a visitor. */
export async function getSession(): Promise<'USER' | 'DEMO' | null> {
  if (!accessToken && localStorage.getItem(HINT)) await refresh(null)
  if (!accessToken) return null
  const payload = accessToken.split('.')[1]!.replace(/-/g, '+').replace(/_/g, '/')
  return JSON.parse(atob(payload)).role === 'DEMO' ? 'DEMO' : 'USER'
}

export async function signIn(kind: 'login' | 'register', email: string, password: string) {
  const response = await fetch(`/api/auth/${kind}`, send('POST', { email, password }))
  if (!response.ok) throw await toError(response)
  signedIn((await response.json()).accessToken)
}

export async function signOut() {
  await fetch('/api/auth/logout', { method: 'POST' })
  accessToken = null
  localStorage.removeItem(HINT)
}

const send = (method: string, body: unknown): RequestInit => ({
  method,
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
})

/** Starts a private copy of the sample claim, with no sign-up. */
export async function startSample(): Promise<string> {
  const response = await fetch('/api/demo', { method: 'POST' })
  if (!response.ok) throw await toError(response)
  const session = await response.json()
  signedIn(session.accessToken)
  await startReading(session.caseId)
  return session.caseId
}

export const getSettings = () => json<{ uploadsEnabled: boolean; sourceUrl: string | null }>(fetch('/api/demo/settings'))
export const sampleClaim = () => json<Claim>(fetch('/api/demo/case'))
export const sampleReport = () => json<Report>(fetch('/api/demo/report'))
export const listCases = () => json<CaseSummary[]>(call('/cases'))
export const createCase = (title: string) => json<CaseSummary>(call('/cases', send('POST', { title })))
export const deleteCase = (id: string) => call(`/cases/${id}`, { method: 'DELETE' })
export const startReading = (id: string) => call(`/cases/${id}/process`, { method: 'POST' })
export const saveClaim = (id: string, claim: Claim<string>) => call(`/cases/${id}/extraction`, send('PUT', claim))
export function uploadDocument(id: string, type: DocumentType, file: File) {
  const body = new FormData()
  body.append('type', type)
  body.append('file', file)
  return json<CaseDetail>(call(`/cases/${id}/documents`, { method: 'POST', body }))
}
export const getCase = (id: string) => json<CaseDetail>(call(`/cases/${id}`))
export const getReport = (id: string) => json<Report>(call(`/cases/${id}/findings`))
export const startAudit = (id: string) => call(`/cases/${id}/audit`, { method: 'POST' })
export const getFile = async (id: string, documentId: string) =>
  (await call(`/cases/${id}/documents/${documentId}/file`)).blob()

/** Null when the page is not a scan. */
export async function getScan(id: string, documentId: string, page: number): Promise<Scan | null> {
  const response = await call(`/cases/${id}/documents/${documentId}/pages/${page}/scan`)
  return response.status === 204 ? null : response.json()
}

export const getLetter = (id: string) => json<Letter>(call(`/cases/${id}/letter`))
export const saveLetter = (id: string, content: string, basis: string) =>
  call(`/cases/${id}/letter`, send('PUT', { content, basis }))
export const discardLetter = (id: string) => call(`/cases/${id}/letter`, { method: 'DELETE' })
export const getLetterPdf = async (id: string) => (await call(`/cases/${id}/letter/pdf`)).blob()

export const searchPolicy = (id: string, question: string) =>
  json<PolicyMatches>(call(`/cases/${id}/policy/search`, send('POST', { question })))
export const explainPolicy = (id: string, question: string) =>
  json<Explanation>(call(`/cases/${id}/policy/answer`, send('POST', { question })))

/** Null when nothing has been read or entered yet. */
export async function getClaim(id: string): Promise<Claim | null> {
  const response = await call(`/cases/${id}/extraction`)
  return response.status === 204 ? null : response.json()
}

/** Splits received server-sent events from the unfinished rest. */
export function parseEvents(text: string): { events: ProgressEvent[]; rest: string } {
  const blocks = text.split('\n\n')
  const rest = blocks.pop() ?? ''
  const events = blocks.flatMap((block) => {
    const data = block.split('\n').filter((line) => line.startsWith('data:')).map((line) => line.slice(5)).join('\n')
    return data ? [JSON.parse(data) as ProgressEvent] : []
  })
  return { events, rest }
}

/** Reads progress until the server ends the stream. EventSource cannot send the access token, so fetch is used. */
export async function followProgress(id: string, after: number, signal: AbortSignal, onEvent: (event: ProgressEvent) => void) {
  const response = await call(`/cases/${id}/events`, { signal, headers: { 'Last-Event-ID': String(after) } })
  const reader = response.body!.pipeThrough(new TextDecoderStream()).getReader()
  let pending = ''
  for (;;) {
    const { done, value } = await reader.read()
    if (done) return
    const { events, rest } = parseEvents(pending + value)
    pending = rest
    events.forEach(onEvent)
  }
}
