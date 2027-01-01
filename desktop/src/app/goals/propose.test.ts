import { expect, it } from "vitest";
import { propose } from "./propose";

it("uses workspace time, evening input and the next Monday for a fortnight", () => {
  const hours = propose(
    "Australia/Sydney",
    "下周开始，两周 PTE，每晚7点半到9点",
    14,
    undefined,
    new Date("2027-01-01T10:00:00Z"),
  );
  expect(hours).toHaveLength(14);
  expect(hours[0]).toEqual({ day: "2027-01-04", start: "19:30", end: "21:00" });
  expect(hours[13]?.day).toBe("2027-01-17");
});
it("never backdates a default after the evening start", () => {
  expect(
    propose("Australia/Sydney", "PTE", 1, undefined, new Date("2027-01-01T10:00:00Z"))[0],
  ).toEqual({ day: "2027-01-02", start: "19:00", end: "22:00" });
  expect(
    propose(
      "UTC",
      "tomorrow 08:15-10:30",
      1,
      undefined,
      new Date("2027-01-01T21:00:00Z"),
    )[0],
  ).toEqual({ day: "2027-01-02", start: "08:15", end: "10:30" });
});
