import type { Claim } from './api'
import { date, rupees } from './text'

/** The hospital bill as one sheet. Charges in question are drawn over with a marker. */
export function BillTable({ claim, marked }: { claim: Claim; marked: Set<string> }) {
  const rows = claim.items.map((item) => ({
    ...item,
    cuts: claim.deductions.filter((d) => d.billItemId === item.id),
  }))
  const unmatched = claim.deductions.filter((d) => !d.billItemId)
  return (
    <table className="bill">
      <caption>Hospital bill, and what the insurer cut</caption>
      <thead>
        <tr>
          <th scope="col">Charge</th>
          <th scope="col">Billed</th>
          <th scope="col">Cut</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr key={row.id} className={marked.has(row.id) ? 'marked' : undefined}>
            <th scope="row">
              <span className="pen">{row.description}</span>
              {row.serviceDate && <small>{date(row.serviceDate)}</small>}
            </th>
            <td>{rupees(row.amount)}</td>
            <td className="cut">
              {row.cuts.length === 0 ? 'None' : row.cuts.map((c) => <div key={c.id}>{rupees(c.amount)}</div>)}
            </td>
          </tr>
        ))}
        {unmatched.map((cut) => (
          <tr key={cut.id}>
            <th scope="row">{cut.reasonText ?? 'Deduction not linked to a charge'}</th>
            <td></td>
            <td className="cut">{rupees(cut.amount)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
