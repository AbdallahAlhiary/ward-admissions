// Dates and times are shown in the hospital's time zone, not the browser's, so that a doctor abroad and a nurse on
// the ward read the same clock. The API works the same way: times are UTC instants, "dates" (expected discharge,
// date of birth, report periods) are hospital calendar dates.

export const HOSPITAL_TIME_ZONE: string = import.meta.env.VITE_HOSPITAL_TIME_ZONE ?? "Asia/Amman";
const LOCALE = "en-GB";

const dateFormat = new Intl.DateTimeFormat(LOCALE, {
  timeZone: HOSPITAL_TIME_ZONE,
  day: "numeric",
  month: "short",
  year: "numeric",
});
const shortDateFormat = new Intl.DateTimeFormat(LOCALE, {
  timeZone: HOSPITAL_TIME_ZONE,
  day: "numeric",
  month: "short",
});
const timeFormat = new Intl.DateTimeFormat(LOCALE, {
  timeZone: HOSPITAL_TIME_ZONE,
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});
const isoDateParts = new Intl.DateTimeFormat("en-CA", {
  timeZone: HOSPITAL_TIME_ZONE,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

/** Today's date in the hospital, as yyyy-MM-dd. */
export function hospitalToday(now: Date = new Date()): string {
  return isoDateParts.format(now);
}

/** The hospital date of an instant, as yyyy-MM-dd. */
export function hospitalDateOf(instant: string | Date): string {
  return isoDateParts.format(typeof instant === "string" ? new Date(instant) : instant);
}

export function addDays(isoDate: string, days: number): string {
  const [y, m, d] = isoDate.split("-").map(Number) as [number, number, number];
  const date = new Date(Date.UTC(y, m - 1, d + days));
  return date.toISOString().slice(0, 10);
}

/** Whole days from a to b (both yyyy-MM-dd). */
export function daysBetween(a: string, b: string): number {
  const parse = (s: string) => {
    const [y, m, d] = s.split("-").map(Number) as [number, number, number];
    return Date.UTC(y, m - 1, d);
  };
  return Math.round((parse(b) - parse(a)) / 86_400_000);
}

/** A calendar date (yyyy-MM-dd) such as a date of birth: formatted without any time zone shift. */
export function formatDate(isoDate: string | null | undefined): string {
  if (!isoDate) return "—";
  const [y, m, d] = isoDate.split("-").map(Number) as [number, number, number];
  return new Intl.DateTimeFormat(LOCALE, { timeZone: "UTC", day: "numeric", month: "short", year: "numeric" }).format(
    new Date(Date.UTC(y, m - 1, d)),
  );
}

export function formatDateShort(isoDate: string): string {
  const [y, m, d] = isoDate.split("-").map(Number) as [number, number, number];
  return new Intl.DateTimeFormat(LOCALE, { timeZone: "UTC", day: "numeric", month: "short" }).format(
    new Date(Date.UTC(y, m - 1, d)),
  );
}

export function formatDateTime(instant: string | null | undefined): string {
  if (!instant) return "—";
  const date = new Date(instant);
  return `${dateFormat.format(date)}, ${timeFormat.format(date)}`;
}

export function formatTime(instant: string): string {
  return timeFormat.format(new Date(instant));
}

/** "14:05" today, "Tue 9 Dec, 14:05" otherwise. */
export function formatWhen(instant: string, now: Date = new Date()): string {
  const date = new Date(instant);
  if (hospitalDateOf(date) === hospitalToday(now)) return timeFormat.format(date);
  return `${shortDateFormat.format(date)}, ${timeFormat.format(date)}`;
}

/** "in 25 min", "2 h 10 min ago", rounded to minutes. */
export function relativeTime(instant: string, now: Date = new Date()): string {
  const minutes = Math.round((new Date(instant).getTime() - now.getTime()) / 60_000);
  const abs = Math.abs(minutes);
  let text: string;
  if (abs < 1) return "now";
  if (abs < 60) text = `${abs} min`;
  else if (abs < 48 * 60) {
    const h = Math.floor(abs / 60);
    const m = abs % 60;
    text = m === 0 ? `${h} h` : `${h} h ${m} min`;
  } else text = `${Math.round(abs / 1440)} days`;
  return minutes > 0 ? `in ${text}` : `${text} ago`;
}

/** Age in whole years on the hospital's today. */
export function ageOn(dateOfBirth: string, today: string = hospitalToday()): number {
  const [by, bm, bd] = dateOfBirth.split("-").map(Number) as [number, number, number];
  const [ty, tm, td] = today.split("-").map(Number) as [number, number, number];
  let age = ty - by;
  if (tm < bm || (tm === bm && td < bd)) age -= 1;
  return age;
}

export function titleCase(value: string): string {
  return value
    .toLowerCase()
    .split("_")
    .map((w, i) => (i === 0 ? w.charAt(0).toUpperCase() + w.slice(1) : w))
    .join(" ");
}

export function initials(name: string): string {
  const words = name.replace(/^Dr\.?\s+/i, "").split(/\s+/).filter(Boolean);
  return ((words[0]?.[0] ?? "") + (words.length > 1 ? (words[words.length - 1]?.[0] ?? "") : "")).toUpperCase();
}

export function pluralize(count: number, one: string, many = one + "s"): string {
  return `${count} ${count === 1 ? one : many}`;
}

/** A datetime-local input value (hospital time) for an instant. */
export function toLocalInput(instant: Date): string {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: HOSPITAL_TIME_ZONE,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).formatToParts(instant);
  const get = (type: string) => parts.find((p) => p.type === type)?.value ?? "00";
  return `${get("year")}-${get("month")}-${get("day")}T${get("hour")}:${get("minute")}`;
}

/** Converts a datetime-local value entered in hospital time to a UTC instant. */
export function fromLocalInput(value: string): string {
  // Start from the value read as UTC, then correct by the zone's offset at that moment (twice, for DST edges).
  const [datePart, timePart] = value.split("T") as [string, string];
  const [y, mo, d] = datePart.split("-").map(Number) as [number, number, number];
  const [h, mi] = timePart.split(":").map(Number) as [number, number];
  const wanted = Date.UTC(y, mo - 1, d, h, mi);
  let guess = wanted;
  for (let i = 0; i < 2; i++) {
    const shown = toLocalInput(new Date(guess));
    const [sd, st] = shown.split("T") as [string, string];
    const [sy, smo, sdd] = sd.split("-").map(Number) as [number, number, number];
    const [sh, smi] = st.split(":").map(Number) as [number, number];
    guess += wanted - Date.UTC(sy, smo - 1, sdd, sh, smi);
  }
  return new Date(guess).toISOString();
}
