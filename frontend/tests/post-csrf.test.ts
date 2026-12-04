import { afterAll, afterEach, beforeAll, expect, it, vi } from "vitest";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { z } from "zod";
import { post, resetPostCsrf } from "../src/shared/http";
import { login, logout } from "../src/shared/session";

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => {
  server.resetHandlers();
  resetPostCsrf();
  vi.restoreAllMocks();
});
afterAll(() => server.close());
const schema = z.object({ ok: z.boolean() });
function setup(failures = 0) {
  const calls: string[] = [];
  let tokens = 0;
  let posts = 0;
  server.use(
    http.get("/api/auth/csrf", () => {
      calls.push("csrf");
      return HttpResponse.json({
        token: `synthetic-${++tokens}`,
        headerName: "X-CSRF-TOKEN",
      });
    }),
    http.post("/api/test", ({ request }) => {
      calls.push(request.headers.get("X-CSRF-TOKEN")!);
      return ++posts <= failures
        ? new HttpResponse(null, { status: 403 })
        : HttpResponse.json({ ok: true });
    }),
    http.post("/api/auth/login", () => new HttpResponse(null, { status: 200 })),
    http.post(
      "/api/auth/logout",
      () => new HttpResponse(null, { status: 200 }),
    ),
  );
  return calls;
}
it("refreshes CSRF after 403 and retries exactly once", async () => {
  const calls = setup(1);
  await expect(post("/test", {}, schema)).resolves.toEqual({ ok: true });
  expect(calls).toEqual(["csrf", "synthetic-1", "csrf", "synthetic-2"]);
});
it("stops after a second 403", async () => {
  const calls = setup(3);
  await expect(post("/test", {}, schema)).rejects.toMatchObject({
    status: 403,
  });
  expect(calls).toEqual(["csrf", "synthetic-1", "csrf", "synthetic-2"]);
});
it("reuses a token for five minutes then obtains a new one", async () => {
  let now = 1000;
  vi.spyOn(Date, "now").mockImplementation(() => now);
  const calls = setup();
  await post("/test", {}, schema);
  now += 299999;
  await post("/test", {}, schema);
  now += 2;
  await post("/test", {}, schema);
  expect(calls).toEqual([
    "csrf",
    "synthetic-1",
    "synthetic-1",
    "csrf",
    "synthetic-2",
  ]);
});
it("clears the cached POST token across login and logout", async () => {
  const calls = setup();
  await post("/test", {}, schema);
  await login("synthetic", "synthetic");
  await post("/test", {}, schema);
  await logout();
  await post("/test", {}, schema);
  expect(calls).toEqual([
    "csrf",
    "synthetic-1",
    "csrf",
    "csrf",
    "synthetic-3",
    "csrf",
    "csrf",
    "synthetic-5",
  ]);
});
