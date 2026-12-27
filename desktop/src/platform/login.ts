import { invoke, isTauri } from "@tauri-apps/api/core";
import type { components } from "../shared/contracts/java";

export type Credentials = components["schemas"]["LoginRequest"];
type Profile = Required<components["schemas"]["LoginResponse"]>;
type Reply = { version: number; requestId: string } & (
  { ok: true; data: Profile } | { ok: false; error: { code: string } }
);

export async function login(args: Credentials) {
  if (!isTauri()) throw new Error("DESKTOP_REQUIRED");
  const requestId = crypto.randomUUID();
  const reply = await invoke<Reply>("login", { version: 1, requestId, args });
  if (reply.version !== 1 || reply.requestId !== requestId)
    throw new Error("UNAVAILABLE");
  if (!reply.ok) throw new Error(reply.error.code);
  if (reply.data.username !== args.username || !reply.data.zone)
    throw new Error("UNAVAILABLE");
  return reply.data;
}
