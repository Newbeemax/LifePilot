import { clock, minutes, dayInZone, shiftDay } from "../../features/plans/PlanDraft";
import type { Hour } from "../../platform/goals";
// These are editable proposals in workspace time. Only the server can allocate real slots.
export function propose(
  zone: string,
  note: string,
  count: number,
  first?: string,
  now = new Date(),
): Hour[] {
  const today = dayInZone(zone, now);
  const local = new Intl.DateTimeFormat("en-GB", {
    timeZone: zone,
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).format(now);
  const time = note.match(
    /(早上|上午|下午|晚上|晚)?\s*(?<!\d)([01]?\d|2[0-3])(?:[:：]([0-5]\d)|点(半)?)(?:\s*(?:-|–|—|~|到|至|to)\s*(早上|上午|下午|晚上|晚)?\s*([01]?\d|2[0-3])(?:[:：]([0-5]\d)|点(半)?))?/i,
  );
  function number(
    prefix: string | undefined,
    h: string | undefined,
    m: string | undefined,
    half: string | undefined,
  ) {
    return (
      (+String(h) + (prefix && /下|晚/.test(prefix) && Number(h) < 12 ? 12 : 0)) * 60 +
      (half ? 30 : Number(m ?? 0))
    );
  }
  const from = time
    ? number(time[1], time[2], time[3], time[4])
    : /早上|上午|morning/i.test(note)
      ? 540
      : 1140;
  const until = time?.[6]
    ? number(time[5] ?? time[1], time[6], time[7], time[8])
    : Math.min(1439, from + 180);
  const date = note.match(/\b20\d\d-\d\d-\d\d\b/)?.[0];
  const monday = 7 - ((new Date(today + "T12:00:00Z").getUTCDay() + 6) % 7);
  const offset = /下周|next week/i.test(note)
    ? monday
    : /后天/.test(note)
      ? 2
      : /明天|明日|tomorrow/i.test(note)
        ? 1
        : /今天|今日|today/i.test(note)
          ? 0
          : minutes(local) >= from
            ? 1
            : 0;
  const day =
    first ??
    (date &&
    date >= today &&
    date <= shiftDay(today, 14) &&
    Number.isFinite(Date.parse(date))
      ? date
      : shiftDay(today, offset));
  return spread({ day, start: clock(from), end: clock(until) }, count);
}
export function spread(base: Hour, count: number) {
  return Array.from({ length: count }, (_, i) => ({
    ...base,
    day: shiftDay(base.day, i),
  }));
}
