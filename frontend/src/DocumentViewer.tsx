import { lazy, Suspense, type Ref } from 'react'
import type { CaseDetail, DocumentType } from './api'

// The PDF reader is most of the download, and the figures should not wait for it
const PdfPane = lazy(() => import('./PdfPane'))
const TABS: [DocumentType, string][] = [['POLICY', 'Policy'], ['BILL', 'Bill'], ['DECISION', 'Insurer’s letter']]

export interface View {
  type: DocumentType
  page: number
}

interface Props {
  detail: CaseDetail
  view: View
  phrases: string[]
  onView: (view: View) => void
  ref?: Ref<HTMLElement>
}

/** The three uploaded PDFs, one at a time. */
export function DocumentViewer({ detail, view, phrases, onView, ref }: Props) {
  const file = detail.documents.find((d) => d.type === view.type)
  return (
    <section className="viewer sheet" ref={ref} aria-label="Documents">
      <div className="tabs">
        {TABS.map(([type, label]) => (
          <button key={type} type="button" aria-pressed={type === view.type} onClick={() => onView({ type, page: 1 })}>{label}</button>
        ))}
      </div>
      {file ? (
        <Suspense fallback={<p className="quiet pad">Opening the document…</p>}>
          <PdfPane key={file.id} caseId={detail.summary.id} documentId={file.id} scanned={file.scanned} page={view.page} phrases={phrases}
            onPage={(page) => onView({ type: view.type, page })} />
        </Suspense>
      ) : <p className="quiet pad">This document is no longer stored.</p>}
    </section>
  )
}
