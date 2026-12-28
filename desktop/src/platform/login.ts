import type { components } from "../shared/contracts/java";
import { isRecord, request } from "./ipc";

export type Credentials = components["schemas"]["LoginRequest"];
type Profile = Required<components["schemas"]["LoginResponse"]>;

/** Expose profile fields only. The native session owns both credentials. */
export async function login(args: Credentials): Promise<Profile> {
  const data = await request("login", args);
  if (
    !isRecord(data) ||
    data.username !== args.username ||
    typeof data.zone !== "string" ||
    !data.zone
  )
    throw new Error("UNAVAILABLE");
  return { username: args.username, zone: data.zone };
}
