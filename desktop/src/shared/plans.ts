import type { components } from "./contracts/java";
export type Day = components["schemas"]["PlanDay"];
export type Item = components["schemas"]["PlanItem"];
/** A two-day move must never be split into two independent confirmations. */
export interface PlanApi {
  load(day: string): Promise<Day>;
  confirm(days: Day[]): Promise<Day[]>;
}
