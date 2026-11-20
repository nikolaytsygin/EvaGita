import { useNavigate } from 'react-router-dom'
import { taskCalendarChanged } from '../../api/tasks'
import { useEffect, useState } from 'react'
import { getCalendar, type CalendarResponse } from '../../api/calendar'

const weekdays = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Вс']
const monthFormatter = new Intl.DateTimeFormat('ru-RU', { month: 'long', year: 'numeric', timeZone: 'UTC' })
export default function Calendar({ businessDate }: { businessDate: string }) {
  const navigate = useNavigate()
  const [month, setMonth] = useState(businessDate.slice(0, 7))
  const [data, setData] = useState<CalendarResponse | null>(null)
  const [error, setError] = useState('')
  const [year, monthNumber] = month.split('-').map(Number)
  const days = new Date(Date.UTC(year, monthNumber, 0)).getUTCDate()
  const offset = (new Date(Date.UTC(year, monthNumber - 1, 1)).getUTCDay() + 6) % 7

  useEffect(() => {
    const from = `${month}-01`
    const to = new Date(Date.UTC(year, monthNumber, 0)).toISOString().slice(0, 10)
    let active = true
    let request = 0
    const refresh = () => {
      const current = ++request
      void getCalendar(from, to).then((value) => {
        if (active && request === current) {
          setData(value)
          setError('')
        }
      }).catch(() => {
        if (active && request === current) setError('Не удалось загрузить календарь.')
      })
    }
    refresh()
    window.addEventListener(taskCalendarChanged, refresh)
    return () => {
      active = false
      window.removeEventListener(taskCalendarChanged, refresh)
    }
  }, [month, year, monthNumber])

  const shiftMonth = (delta: number) => {
    const next = new Date(Date.UTC(year, monthNumber - 1 + delta, 1))
    const nextMonth = `${next.getUTCFullYear()}-${String(next.getUTCMonth() + 1).padStart(2, '0')}`
    setMonth(nextMonth)
  }

  const formattedMonth = monthFormatter.format(new Date(Date.UTC(year, monthNumber - 1, 1))).replace(/\s*г\.$/, '')
  const monthTitle = formattedMonth[0].toUpperCase() + formattedMonth.slice(1)

  return (
    <section className="dashboard-panel calendar-panel" aria-labelledby="calendar-title">
      <div className="panel-heading">
        <button type="button" aria-label="Предыдущий месяц" onClick={() => shiftMonth(-1)}>‹</button>
        <h2 id="calendar-title">{monthTitle}</h2>
        <button type="button" aria-label="Следующий месяц" onClick={() => shiftMonth(1)}>›</button>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="calendar-weekdays" aria-hidden="true">{weekdays.map((day) => <span key={day}>{day}</span>)}</div>
      <div className="calendar-grid" role="grid" aria-label={`Календарь на ${monthTitle}`}>
        {Array.from({ length: offset + days }, (_, index) => {
          if (index < offset) return <span key={`empty-${index}`} aria-hidden="true" />
          const date = `${month}-${String(index - offset + 1).padStart(2, '0')}`
          const dayTasks = data?.tasks.filter((task) => task.dueDate === date) ?? []
          const isToday = date === businessDate
          return <button type="button" role="gridcell" key={date} aria-label={`${date}, задач: ${dayTasks.length}`} onClick={() => {
            const filters = new URLSearchParams({ dueDateFrom: date, dueDateTo: date })
            navigate(`/tasks?${filters}`)
          }} className={`${dayTasks.length ? 'has-tasks' : ''} ${isToday ? 'today' : ''}`}><span>{index - offset + 1}</span>{dayTasks.length > 0 && <small className="calendar-task-dots" aria-hidden="true">{dayTasks.slice(0, 3).map((task) => <i key={task.id} className={task.status === 'DONE' ? 'is-done' : undefined} />)}</small>}</button>
        })}
      </div>
    </section>
  )
}
