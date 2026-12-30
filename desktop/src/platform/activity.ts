import { isRecord, request } from "./ipc";

type Command =
  | { action: "view"; day?: string }
  | { action: "start"; foreground: true; active: true; idle: boolean }
  | { action: "pause" | "clear" | "revoke" }
  | { action: "exclude" | "include"; app: string };
export interface ActivityView {
  running: boolean;
  idle: boolean;
  day: string;
  excluded: string[];
  totals: { app: string; ms: number }[];
}

/** Only executable names cross the settings boundary, never paths or window text. */
export function validName(name: string) {
  return (
    name.length > 4 &&
    new TextEncoder().encode(name).length <= 255 &&
    /\.exe$/i.test(name) &&
    !/[\\/:*?"<>|\p{C}]/u.test(name)
  );
}

export async function activity(command: Command): Promise<ActivityView> {
  const data = await request("activity", command);
  if (
    !isRecord(data) ||
    typeof data.running !== "boolean" ||
    typeof data.idle !== "boolean" ||
    typeof data.day !== "string" ||
    !/^\d{4}-\d\d-\d\d$/.test(data.day) ||
    !Array.isArray(data.excluded) ||
    !data.excluded.every((a) => typeof a === "string" && validName(a)) ||
    !Array.isArray(data.totals) ||
    !data.totals.every(
      (a) =>
        isRecord(a) &&
        typeof a.app === "string" &&
        validName(a.app) &&
        typeof a.ms === "number" &&
        Number.isSafeInteger(a.ms) &&
        a.ms > 0,
    )
  )
    throw new Error("UNAVAILABLE");
  return {
    running: data.running,
    idle: data.idle,
    day: data.day,
    excluded: data.excluded,
    totals: data.totals,
  };
}
