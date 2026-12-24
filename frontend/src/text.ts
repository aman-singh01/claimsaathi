const whole = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })
const exact = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' })

/** 164000 becomes ₹1,64,000. Paise are shown only when there are some. */
export const rupees = (amount: number) => (Number.isInteger(amount) ? whole : exact).format(amount)

/** The rules write amounts as 28500.00 and dates as 2026-11-02. */
export const readable = (calculation: string) =>
  calculation
    .replace(/\b\d+\.\d{2}\b(?!%)/g, (amount) => rupees(Number(amount)))
    .replace(/\b\d{4}-\d{2}-\d{2}\b/g, date)

export const date = (iso: string) =>
  new Date(`${iso}T00:00:00Z`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' })

/** The parts of a letter still to be filled in, written as [Your name]. */
export const openBlanks = (letter: string, blanks: string[]) => blanks.filter((blank) => letter.includes(`[${blank}]`))

export const fillBlanks = (letter: string, answers: Record<string, string>) =>
  Object.entries(answers).reduce(
    (text, [blank, answer]) => (answer.trim() ? text.replaceAll(`[${blank}]`, () => answer.trim()) : text), letter)

export type Range = [start: number, end: number]
const LETTER = /[\p{L}\p{N}]/u

/**
 * Finds phrases in the pieces of text that make up a PDF page. A phrase may run over several
 * pieces, and spaces and punctuation may differ. Returns the ranges to mark in each piece.
 */
export function findPhrases(pieces: string[], phrases: string[]): Range[][] {
  let page = ''
  const origin: { piece: number; at: number; startsWord: boolean }[] = []
  pieces.forEach((text, piece) => {
    let startsWord = true
    for (let at = 0; at < text.length; at++) {
      const character = text[at]!
      if (LETTER.test(character)) {
        // Lower-casing can lengthen a character, which would shift every later position
        const lower = character.toLowerCase()
        page += lower.length === 1 ? lower : character
        origin.push({ piece, at, startsWord })
        startsWord = false
      } else {
        startsWord = true
      }
    }
  })
  const found: Range[][] = pieces.map(() => [])
  for (const phrase of phrases) {
    const wanted = Array.from(phrase.toLowerCase()).filter((c) => LETTER.test(c)).join('')
    if (!wanted) continue
    for (let start = page.indexOf(wanted); start >= 0; start = page.indexOf(wanted, start + 1)) {
      const end = start + wanted.length
      if (!origin[start]!.startsWord || (origin[end] && !origin[end].startsWord)) continue
      const letters = origin.slice(start, end)
      for (const piece of new Set(letters.map((l) => l.piece))) {
        const inPiece = letters.filter((l) => l.piece === piece)
        found[piece]!.push([inPiece[0]!.at, inPiece.at(-1)!.at + 1])
      }
    }
  }
  return found
}

const escape = (text: string) =>
  text.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`)

/** Safe HTML for one piece of text with its ranges marked. */
export function markHtml(text: string, ranges: Range[]): string {
  let html = ''
  let done = 0
  for (const [start, end] of [...ranges].sort((a, b) => a[0] - b[0])) {
    if (start < done) continue
    html += `${escape(text.slice(done, start))}<mark>${escape(text.slice(start, end))}</mark>`
    done = end
  }
  return html + escape(text.slice(done))
}
