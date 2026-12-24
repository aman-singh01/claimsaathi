import 'react-pdf/dist/Page/TextLayer.css'
import { useQuery } from '@tanstack/react-query'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Document, Page, pdfjs } from 'react-pdf'
import { getFile, getScan } from './api'
import { findPhrases, markHtml, type Range } from './text'

pdfjs.GlobalWorkerOptions.workerSrc = new URL('pdfjs-dist/build/pdf.worker.min.mjs', import.meta.url).toString()
const OPTIONS = { standardFontDataUrl: '/fonts/' }

interface Props {
  caseId: string
  documentId: string
  scanned: boolean
  page: number
  phrases: string[]
  onPage: (page: number) => void
}

/** The original PDF with phrases marked, so a finding can be checked against its source. */
export default function PdfPane({ caseId, documentId, scanned, page, phrases, onPage }: Props) {
  const file = useQuery({
    queryKey: ['file', documentId],
    queryFn: () => getFile(caseId, documentId),
    staleTime: Infinity,
  })
  const scan = useQuery({
    queryKey: ['scan', documentId, page],
    queryFn: () => getScan(caseId, documentId, page),
    enabled: scanned,
    staleTime: Infinity,
  })
  const box = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(0)
  const [pages, setPages] = useState(0)
  const [pieces, setPieces] = useState<string[]>([])
  const [missing, setMissing] = useState(false)

  useEffect(() => {
    const observer = new ResizeObserver(([entry]) => setWidth(Math.floor(entry!.contentRect.width)))
    observer.observe(box.current!)
    return () => observer.disconnect()
  }, [])

  const wanted = phrases.join('\n')
  const words = scan.data?.words
  const source = useMemo(() => words?.map((word) => word.text) ?? pieces, [words, pieces])
  const ranges = useMemo<Range[][]>(() => findPhrases(source, wanted.split('\n')), [source, wanted])
  const draw = useCallback(
    ({ str, itemIndex }: { str: string; itemIndex: number }) => markHtml(str, ranges[itemIndex] ?? []), [ranges])

  const showMark = () => {
    const mark = box.current?.querySelector('mark')
    setMissing(wanted !== '' && source.length > 0 && !ranges.some((range) => range.length > 0))
    if (mark) {
      const top = mark.getBoundingClientRect().top - box.current!.getBoundingClientRect().top
      box.current!.scrollTop += top - box.current!.clientHeight / 3
    }
  }

  // A scan has no text of its own to mark, so its marks are drawn over the image
  useEffect(() => {
    if (words) showMark()
    // Runs again only when the marks change; showMark itself is new on every render
  }, [words, ranges])

  return (
    <>
      <div className="pdf" ref={box} tabIndex={0} aria-label="Document page">
        {file.isError && <p role="alert" className="error pad">{file.error.message}</p>}
        {width > 0 && file.data && (
          <Document file={file.data} options={OPTIONS} onLoadSuccess={(pdf) => setPages(pdf.numPages)}
            loading={<p className="quiet pad">Opening the document…</p>}
            error={<p role="alert" className="error pad">This PDF could not be shown.</p>}>
            {!scan.isLoading && <Page pageNumber={page} width={width} rotate={scan.data?.rotation} renderAnnotationLayer={false} customTextRenderer={draw}
              onGetTextSuccess={(text) => setPieces(text.items.map((item) => ('str' in item ? item.str : '')))}
              onRenderSuccess={() => words && showMark()} onRenderTextLayerSuccess={() => !words && showMark()} loading="">
              {words?.map((word, i) => ranges[i]!.length > 0 && (
                <mark key={i} className="on-scan"
                  style={{ left: `${word.x * 100}%`, top: `${word.y * 100}%`, width: `${word.w * 100}%`, height: `${word.h * 100}%` }} />
              ))}
            </Page>}
          </Document>
        )}
      </div>
      <div className="pager">
        <button onClick={() => onPage(page - 1)} disabled={page <= 1}>Previous page</button>
        <span>Page {page}{pages > 0 && ` of ${pages}`}</span>
        <button onClick={() => onPage(page + 1)} disabled={page >= pages}>Next page</button>
      </div>
      {missing && <p className="quiet pad">The marked wording is not on this page, or its text could not be matched.</p>}
    </>
  )
}
