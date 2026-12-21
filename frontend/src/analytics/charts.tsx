import { Bar, BarChart, CartesianGrid, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { displayMoney, monthTitle, type Month, type Spending } from './api'

const colors = ['#1f8062', '#dda867', '#6fa898', '#b66e5a', '#8f91bb', '#c2a15b', '#8eafcb', '#db8f9c', '#99a59e']

export function CashFlow({ months, currency }: { months: Month[]; currency: string }) {
  const data = months.map(month => ({
    ...month,
    title: monthTitle(month.month),
    // The chart library needs numbers for pixel positions. Text and tooltip values use the original strings.
    incomeCoordinate: Number(month.income),
    expenseCoordinate: Number(month.expenses),
  }))
  return <section className="analytics-panel" aria-labelledby="cash-flow-title">
    <div className="analytics-panel-header">
      <div><h2 id="cash-flow-title">Monthly cash flow</h2><p>Income and expenses by posting month</p></div>
      <div className="analytics-legend"><span><i className="income-dot" />Income</span><span><i className="expense-dot" />Expenses</span></div>
    </div>
    <div className="analytics-chart">
      <ResponsiveContainer width="100%" height="100%" minWidth={0}>
        <BarChart data={data} accessibilityLayer margin={{ top: 12, left: 4, right: 8, bottom: 6 }}>
          <CartesianGrid vertical={false} stroke="var(--divider)" strokeDasharray="4 4" />
          <XAxis dataKey="title" tick={{ fill: 'var(--muted)', fontSize: 12 }} tickLine={false}
            axisLine={false} minTickGap={22} tickMargin={8} />
          <YAxis width={52} tick={{ fill: 'var(--muted)', fontSize: 12 }} tickLine={false} axisLine={false}
            tickFormatter={value => new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 }).format(value)} />
          <Tooltip isAnimationActive={false} content={({ active, payload, label }) => {
            const month = payload?.[0]?.payload as Month | undefined
            if (!active || !month) return null
            return <div className="analytics-tooltip"><strong>{label}</strong>
              <span>Income {displayMoney(currency, month.income)}</span>
              <span>Expenses {displayMoney(currency, month.expenses)}</span></div>
          }} />
          <Bar name="Income" dataKey="incomeCoordinate" fill="var(--chart-income)" radius={[5, 5, 0, 0]} maxBarSize={32} isAnimationActive={false} />
          <Bar name="Expenses" dataKey="expenseCoordinate" fill="var(--chart-expense)" radius={[5, 5, 0, 0]} maxBarSize={32} isAnimationActive={false} />
        </BarChart>
      </ResponsiveContainer>
    </div>
    <details className="analytics-chart-data">
      <summary>Monthly totals</summary>
      <div className="analytics-table" role="region" aria-label="Monthly totals table" tabIndex={0}>
        <table aria-label="Monthly income and expenses"><thead><tr><th>Month</th><th>Income</th><th>Expenses</th></tr></thead>
          <tbody>{months.map(month => <tr key={month.month}>
            <th scope="row">{monthTitle(month.month)}</th>
            <td>{displayMoney(currency, month.income)}</td><td>{displayMoney(currency, month.expenses)}</td>
          </tr>)}</tbody>
        </table>
      </div>
    </details>
  </section>
}

export function CategoryChart({ items, currency }: { items: Spending[]; currency: string }) {
  const data = items.map((item, index) => ({
    ...item, coordinate: Number(item.amount), fill: colors[index % colors.length],
  }))
  return <section className="analytics-panel" aria-labelledby="category-spending-title">
    <div className="analytics-panel-header"><div><h2 id="category-spending-title">Spending by category</h2>
      <p>Expenses in the selected period</p></div></div>
    {!items.length ? <p className="analytics-empty">No expenses in this period.</p> : <>
      <div className="analytics-donut">
        <ResponsiveContainer width="100%" height="100%" minWidth={0}>
          <PieChart accessibilityLayer>
            <Pie data={data} dataKey="coordinate" nameKey="label" innerRadius="58%" outerRadius="83%"
              stroke="var(--surface)" strokeWidth={2} isAnimationActive={false} />
            <Tooltip isAnimationActive={false} content={({ active, payload }) => {
              const item = payload?.[0]?.payload as Spending | undefined
              return active && item ? <div className="analytics-tooltip"><strong>{item.label}</strong>
                <span>{displayMoney(currency, item.amount)}</span></div> : null
            }} />
          </PieChart>
        </ResponsiveContainer>
      </div>
      <ul className="analytics-lines category-lines">{data.map(item => <li key={item.key}>
        <span><i className="category-dot" style={{ backgroundColor: item.fill }} />{item.label}</span>
        <strong>{displayMoney(currency, item.amount)}</strong>
      </li>)}</ul>
    </>}
  </section>
}
