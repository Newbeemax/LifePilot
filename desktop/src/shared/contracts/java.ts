// Generated from backend/openapi.json by npm run contracts:generate.
export interface paths {
  "/api/v1/sessions": {
    parameters: {
      query?: never;
      header?: never;
      path?: never;
      cookie?: never;
    };
    get?: never;
    put?: never;
    post: operations["create"];
    delete?: never;
    options?: never;
    head?: never;
    patch?: never;
    trace?: never;
  };
}
export type webhooks = Record<string, never>;
export interface components {
  schemas: {
    LoginRequest: {
      password: string;
      username: string;
    };
    LoginResponse: {
      username?: string;
      zone?: string;
    };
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
export interface operations {
  create: {
    parameters: {
      query?: never;
      header?: never;
      path?: never;
      cookie?: never;
    };
    requestBody: {
      content: {
        "application/json": components["schemas"]["LoginRequest"];
      };
    };
    responses: {
      /** @description OK */
      200: {
        headers: {
          [name: string]: unknown;
        };
        content: {
          "application/json": components["schemas"]["LoginResponse"];
        };
      };
    };
  };
}
