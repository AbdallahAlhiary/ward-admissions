// Who is planned to go home on which day, over the coming week.
import { Link } from "react-router";
import type { AdmissionListItem } from "../../api/generated";
import { addDays, daysBetween, formatDateShort } from "../../lib/format";

export function DischargeWeek({ items, today, meId }: { items: AdmissionListItem[]; today: string; meId?: string | undefined }) {
  const sorted = [...items].sort((a, b) => a.bed.localeCompare(b.bed, undefined, { numeric: true }));
  const late = sorted.filter((a) => a.expectedDischargeDate < today);
  const later = sorted.filter((a) => daysBetween(today, a.expectedDischargeDate) > 6).length;
  const days = Array.from({ length: 7 }, (_, i) => {
    const day = addDays(today, i);
    return { day, title: i === 0 ? "Today" : i === 1 ? "Tomorrow" : formatDateShort(day), people: sorted.filter((a) => a.expectedDischargeDate === day) };
  });
  const columns = [...(late.length ? [{ day: "late", title: "Passed", people: late }] : []), ...days];
  return (
    <>
      <ol className="week">
        {columns.map((c) => (
          <li key={c.day} data-late={c.day === "late" || undefined} data-today={c.day === today || undefined} data-empty={c.people.length === 0 || undefined}>
            <h3>{c.title}</h3>
            {c.people.length === 0 ? (
              <span className="week-none">Nobody</span>
            ) : (
              c.people.map((a) => (
                <Link key={a.id} to={`/admissions/${a.id}`} data-mine={(meId !== undefined && a.attendingDoctorId === meId) || undefined}>
                  <b>{a.bed}</b>
                  <span>{a.patientName}</span>
                </Link>
              ))
            )}
          </li>
        ))}
      </ol>
      {later > 0 && <p className="week-later subtle">{later} planned for later.</p>}
    </>
  );
}
