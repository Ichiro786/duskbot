import { expect, it, vi } from "vitest";
import type { EmailConnectAnswer, EmailStatus } from "../../shared/email.ts";
import { sealValues } from "../../src/lib/card-seal.ts";
import { createCardSealer } from "../card-seal.ts";
import type { RequestAuth } from "../request-auth.ts";
import { createEmailRoutes } from "./email.ts";
import type { RouteContext } from "./table.ts";

const credentials = { address: "a@example.com", password: "synthetic-mailbox-password" };
const session = { kind: "session", scopes: ["admin"] } as unknown as RequestAuth;

function fixture(state: EmailStatus["state"] = "signed-out") {
  const status = () => ({ state, accounts: [] });
  const answer: EmailConnectAnswer = {
    ok: true, account: { address: credentials.address, imapHost: "mail.example.com", connectedAt: "now" },
    inbox: { messages: 1 }, sending: { ok: false },
  };
  const connect = vi.fn(async (): Promise<EmailConnectAnswer> => answer);
  const sealer = createCardSealer();
  const route = createEmailRoutes({ service: { status, disconnect: status, connect }, sealer });
  async function call(method: string, payload?: unknown, auth = session) {
    const json = vi.fn();
    const path = method === "GET" ? "/api/email" : method === "DELETE" ? "/api/email/accounts/a@example.com" : "/api/email/accounts";
    await route({
      method, path, auth, json, readBody: async () => payload,
      req: { headers: { "content-type": "application/json" } }, res: { setHeader: vi.fn() },
    } as unknown as RouteContext);
    expect(json).toHaveBeenCalledOnce();
    const [, statusCode, body] = json.mock.calls[0]!;
    expect(JSON.stringify(body)).not.toContain(credentials.password);
    return { status: statusCode, body };
  }
  const seal = (values: Record<string, string> = credentials) => sealValues(values, sealer.publicKey(), "email.connect", []);
  return { call, seal, sealer, connect, answer };
}

it("advertises sealed connect only where available and denies non-admins", async () => {
  for (const state of ["signed-out", "connected", "unavailable"] as const) {
    const { call } = fixture(state);
    for (const method of ["GET", "DELETE"]) {
      expect((await call(method)).body.sealedConnect).toBe(state === "unavailable" ? undefined : true);
    }
    for (const method of ["GET", "POST", "DELETE"]) {
      expect((await call(method, {}, { kind: "loopback", scopes: ["client"] })).status).toBe(403);
    }
  }
});

it("refuses plaintext even on loopback and refuses every unsealed override", async () => {
  const { call, connect, seal } = fixture();
  for (const auth of [session, { kind: "loopback", scopes: ["admin"] } as const]) {
    expect(await call("POST", credentials, auth)).toMatchObject({ status: 400, body: { code: "seal_required" } });
  }
  const sealed = await seal();
  for (const extra of [{ imapHost: "other.example" }, { smtpHost: null }, { extra: "" }]) {
    expect((await call("POST", { sealed, ...extra })).status).toBe(400);
  }
  expect((await call("POST", { sealed: { ...sealed, password: credentials.password } })).status).toBe(400);
  expect(connect).not.toHaveBeenCalled();
});

it("opens only the intended settings and passes through reading, sending and discovery results", async () => {
  const { call, connect, seal, answer } = fixture();
  const values = { ...credentials, imapHost: "mail.example.com", smtpHost: "smtp.example.com", username: "a", imapPort: "993", smtpPort: "587" };
  expect(await call("POST", { sealed: await seal(values) })).toEqual({ status: 200, body: answer });
  expect(connect).toHaveBeenCalledWith({ ...values, imapPort: 993, smtpPort: 587 });
  const error = { ok: false, error: "Check server settings.", needsServer: true } as const;
  connect.mockResolvedValueOnce(error);
  expect(await call("POST", { sealed: await seal() })).toEqual({ status: 200, body: error });
});

it("rejects invalid ports, unknown fields, wrong purpose and wrong target", async () => {
  const { call, seal, sealer, connect } = fixture();
  const key = sealer.publicKey();
  for (const imapPort of ["0", "65536", "1e2", "1.5", ""]) {
    expect((await call("POST", { sealed: await seal({ ...credentials, imapPort }) })).status).toBe(400);
  }
  for (const sealed of [
    await seal({ ...credentials, extra: "ignored?" }),
    await sealValues(credentials, key, "login.create", []),
    await sealValues(credentials, key, "email.connect", ["someone"]),
  ]) expect((await call("POST", { sealed })).status).toBe(400);
  expect(connect).not.toHaveBeenCalled();
});

it("offers a new key only on rotation and prevents concurrent or re-encoded replay", async () => {
  const { call, seal, sealer, connect } = fixture();
  const old = await sealValues(credentials, createCardSealer().publicKey(), "email.connect", []);
  expect(await call("POST", { sealed: old })).toMatchObject({ status: 409, body: { sealKey: sealer.publicKey() } });
  const sealed = await seal();
  const results = await Promise.all([call("POST", { sealed }), call("POST", { sealed })]);
  expect(results.map((r) => r.status).sort()).toEqual([200, 409]);
  expect(results.find((r) => r.status === 409)!.body).not.toHaveProperty("sealKey");
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
  const enc = sealed.encapsulatedKey;
  const alias = enc.slice(0, -1) + alphabet[alphabet.indexOf(enc.at(-1)!) + 1];
  expect((await call("POST", { sealed: { ...sealed, encapsulatedKey: alias } })).status).toBe(409);
  expect(connect).toHaveBeenCalledOnce();
});
