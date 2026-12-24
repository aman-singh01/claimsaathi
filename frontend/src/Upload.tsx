import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { startReading, uploadDocument, type CaseDetail, type DocumentType } from './api'

const NEEDED: [DocumentType, string, string][] = [
  ['BILL', 'Hospital bill', 'The final bill that lists every charge'],
  ['POLICY', 'Insurance policy', 'The full policy wording, not only the card or schedule'],
  ['DECISION', 'Insurer’s letter', 'The settlement letter that lists what was cut'],
]
const MAX_BYTES = 10 * 1024 * 1024

interface Props {
  detail: CaseDetail
  onChanged: () => Promise<unknown>
  onStarted: () => Promise<unknown>
  /** Given when the documents were already read and nothing has been replaced yet. */
  onBack?: () => void
}

export function Upload({ detail, onChanged, onStarted, onBack }: Props) {
  const { id, title, status, failureReason } = detail.summary
  const read = useMutation({ mutationFn: () => startReading(id), onSuccess: onStarted })
  const alreadyRead = status === 'NEEDS_REVIEW' || status === 'READY'
  const missing = NEEDED.filter(([type]) => !detail.documents.some((d) => d.type === type)).length
  return (
    <main className="narrow">
      <h1>{title}</h1>
      {status === 'FAILED' && <p role="alert" className="error">{failureReason ?? 'The documents could not be read.'}</p>}
      <p>Add these three documents as PDF files, up to 10 MB each. Scans work too, but check the amounts read from them.</p>
      <ul className="uploads">
        {NEEDED.map(([type, label, hint]) => (
          <Slot key={type} caseId={id} type={type} label={label} hint={hint} onChanged={onChanged}
            fileName={detail.documents.find((d) => d.type === type)?.fileName} />
        ))}
      </ul>
      {read.isError && <p role="alert" className="error">{read.error.message}</p>}
      {alreadyRead ? (
        <>
          <p>Replacing a document clears the details and results you have now.</p>
          <button className="link" onClick={onBack}>Keep these documents</button>
        </>
      ) : <button className="primary" onClick={() => read.mutate()} disabled={missing > 0 || read.isPending}>Read the documents</button>}
      {missing > 0 && <p className="quiet">{missing === 1 ? '1 document is' : `${missing} documents are`} still missing.</p>}
    </main>
  )
}

interface SlotProps {
  caseId: string
  type: DocumentType
  label: string
  hint: string
  fileName: string | undefined
  onChanged: () => Promise<unknown>
}

function Slot({ caseId, type, label, hint, fileName, onChanged }: SlotProps) {
  const [problem, setProblem] = useState('')
  const upload = useMutation({ mutationFn: (file: File) => uploadDocument(caseId, type, file), onSuccess: onChanged })
  const choose = (file: File | undefined) => {
    if (!file) return
    const tooBig = file.size > MAX_BYTES
    setProblem(tooBig ? 'This file is larger than 10 MB. Choose a smaller PDF.' : '')
    if (!tooBig) upload.mutate(file)
  }
  const error = problem || upload.error?.message
  return (
    <li className={fileName ? 'done' : undefined}>
      <div>
        <strong>{label}</strong>
        <span>{upload.isPending ? 'Uploading…' : fileName ?? hint}</span>
        {error && <span role="alert" className="error">{error}</span>}
      </div>
      <label className="file">
        {fileName ? 'Replace' : 'Choose PDF'}
        <input type="file" accept="application/pdf,.pdf" disabled={upload.isPending} aria-label={`${fileName ? 'Replace' : 'Choose'} ${label}`}
          onChange={(e) => { choose(e.target.files?.[0]); e.target.value = '' }} />
      </label>
    </li>
  )
}
