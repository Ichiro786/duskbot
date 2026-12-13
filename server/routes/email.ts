// Owner/admin routes for the person's mailboxes. A client session never reaches these: request-auth denies any route not
// on its allow-list. No answer ever carries a password.
import { z } from "zod";

import type { EmailStatus } from "../../shared/email.ts";
import type { CardSealer } from "../card-seal.ts";
import { SEAL_REQUIRED, unsealFields } from "../sealed-fields.ts";
import type { EmailService } from "../email/service.ts";
import { PASS, type RouteHandler } from "./table.ts";

const envelope = z.strictObject({
  sealed: z.strictObject({ keyId: z.string(), encapsulatedKey: z.string(), ciphertext: z.string() }),
});
const port = z.string().regex(/^\d+$/u).transform(Number).pipe(z.number().int().min(1).max(65_535));
const body = z.object({
  address: z.string().trim().min(3).max(320),
  password: z.string().min(1).max(4_096),
  imapHost: z.string().trim().max(253).optional(),
  imapPort: port.optional(),
  smtpHost: z.string().trim().max(253).optional(),
  smtpPort: port.optional(),
  username: z.string().trim().max(320).optional(),
}).strict();

const ACCOUNT = /^\/api\/email\/accounts\/([^/]{3,960})$/u;

function capabilities(status: EmailStatus): EmailStatus {
  return status.state === "unavailable" ? status : { ...status, sealedConnect: true };
}

export function createEmailRoutes(deps: { service: Pick<EmailService, "status" | "connect" | "disconnect">; sealer: CardSealer }): RouteHandler {
  const { service, sealer } = deps;
  return async ({ req, res, path, method, auth, json, readBody }) => {
    if (path !== "/api/email" && !path.startsWith("/api/email/")) return PASS;
    if (!auth.scopes.includes("admin")) return json(res, 403, { error: "Only the owner or an admin can manage the mailboxes." });
    res.setHeader("Cache-Control", "no-store");
    if (path === "/api/email") return method === "GET" ? json(res, 200, capabilities(service.status())) : json(res, 405, { error: "method not allowed" });
    if (path === "/api/email/accounts") {
      if (method !== "POST") return json(res, 405, { error: "method not allowed" });
      if (!String(req.headers["content-type"] ?? "").toLowerCase().startsWith("application/json")) return json(res, 415, { error: "content-type must be application/json" });
      // A relay must never be able to choose where we send the password.
      const request = envelope.safeParse(await readBody(req, 20_480));
      if (!request.success) return json(res, 400, { error: SEAL_REQUIRED, code: "seal_required" });
      const opened = await unsealFields(request.data, { auth, sealer, purpose: "email.connect", target: [], fields: Object.keys(body.shape) });
      if (!opened.ok) return json(res, opened.status, opened.body);
      const parsed = body.safeParse(opened.body);
      if (!parsed.success) return json(res, 400, { error: "Enter your email address and password." });
      const answer = await service.connect(parsed.data);
      return json(res, 200, answer);
    }
    const one = ACCOUNT.exec(path);
    if (one && method === "DELETE") return json(res, 200, capabilities(service.disconnect(decodeURIComponent(one[1]!))));
    return json(res, 404, { error: "not found" });
  };
}
