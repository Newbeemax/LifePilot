// Generated from backend/openapi.json by npm run contracts:generate.
export type paths = Record<string, never>;
export type webhooks = Record<string, never>;
export interface components {
  schemas: {
    ProblemDetail: {
      code: string;
      detail: string;
      /** Format: uri */
      instance: string;
      /** Format: int32 */
      status: number;
      title: string;
      /** Format: uuid */
      traceId: string;
      /** Format: uri */
      type: string;
      violations?: {
        code: string;
        field: string;
      }[];
    };
  };
  responses: never;
  parameters: never;
  requestBodies: never;
  headers: never;
  pathItems: never;
}
export type $defs = Record<string, never>;
export type operations = Record<string, never>;
