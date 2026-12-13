// @vitest-environment happy-dom
import { act, createElement } from "react";
import { createRoot } from "react-dom/client";
import { expect, it, vi } from "vitest";

const { api, seal } = vi.hoisted(() => ({ api: vi.fn(), seal: vi.fn() }));
vi.mock("@/state/store", () => ({ api }));
vi.mock("@/lib/sealed-send", () => ({ sendSealed: seal }));
const { EmailCard } = await import("./EmailCard");
(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

it("posts only a sealed envelope, including typed server fields on retry", async () => {
  const sealed = { keyId: "k", encapsulatedKey: "e", ciphertext: "c" };
  seal.mockImplementation((_purpose, _target, _values, send) => send(sealed));
  api.mockResolvedValueOnce({ state: "signed-out", accounts: [], sealedConnect: true })
    .mockResolvedValue({ ok: false, error: "Enter your server.", needsServer: true });
  const host = document.createElement("div");
  const root = createRoot(host);
  const type = async (selector: string, value: string) => {
    const input = host.querySelector<HTMLInputElement>(selector)!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value")!.set!.call(input, value);
      input.dispatchEvent(new Event("input", { bubbles: true }));
    });
  };
  const submit = () => act(async () => host.querySelector("form")!.requestSubmit());
  try {
    await act(async () => root.render(createElement(EmailCard, { guided: true })));
    const values = { address: "a@example.com", password: "synthetic-mailbox-password" };
    await type('input[type="email"]', values.address);
    await type('input[type="password"]', values.password);
    await submit();
    expect(host.textContent).toContain("Enter your server.");
    await type('input[type="text"]', "imap.example.com");
    await type('input[type="number"]', "993");
    await submit();
    expect(seal).toHaveBeenLastCalledWith("email.connect", [], { ...values, imapHost: "imap.example.com", imapPort: "993" }, expect.any(Function));
    expect(api.mock.calls.slice(1)).toEqual(Array(2).fill(["/api/email/accounts", { method: "POST", body: JSON.stringify({ sealed }) }]));
  } finally { act(() => root.unmount()); }
});
