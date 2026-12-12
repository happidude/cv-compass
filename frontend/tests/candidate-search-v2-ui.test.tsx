import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  MemoryRouter,
  createMemoryRouter,
  RouterProvider,
} from "react-router-dom";
import { afterAll, afterEach, beforeAll, expect, it } from "vitest";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { SearchPage } from "../src/features/candidates/search-page";
import { highlightParts } from "../src/features/candidates/search-v2-snippet";
import { SearchV2Results } from "../src/features/candidates/search-v2-results";

import {
  v2OptionsSchema,
  v2SearchSchema,
} from "../src/features/candidates/search-v2-schema";
import { resetPostCsrf } from "../src/shared/http";
import { searchV2Handlers, searchV2Page } from "../src/mocks/search-v2";
import { filterOptions } from "./fixtures/search-v2";

const server = setupServer(...searchV2Handlers);
beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => {
  server.resetHandlers();
  resetPostCsrf();
});
afterAll(() => server.close());
const evidence = {
  experienceId: null,
  productId: null,
  field: "ABOUT",
  documentId: null,
};
const base = searchV2Page.content[0];
function page(rows: object[]) {
  return v2SearchSchema.parse({ ...searchV2Page, content: rows }).content;
}
function renderRows(rows: object[], keywords: string[] = []) {
  render(
    <MemoryRouter>
      <SearchV2Results rows={page(rows)} keywords={keywords} />
    </MemoryRouter>,
  );
}
it("parses the new options contract and rejects an unknown status", () => {
  expect(v2OptionsSchema.parse(filterOptions).provinces[2].status).toBe(
    "FORMER",
  );
  expect(() =>
    v2OptionsSchema.parse({
      ...filterOptions,
      provinces: [{ code: "x", name: "X", status: "OLD" }],
    }),
  ).toThrow();
});
it("shows province source, reference label, bounded score and null experience", () => {
  renderRows([
    {
      ...base,
      id: 1,
      fullName: "Ứng viên quê quán",
      score: 1.4,
      province: { code: "ha noi", name: "Hà Nội", source: "HOMETOWN" },
      viaReference: true,
      matches: [
        {
          criterion: "FREE_TEXT",
          kind: "REFERENCE",
          score: 0.9,
          value: "Giám đốc minh họa",
          evidence: { ...evidence, field: "REFERENCE_TITLE" },
        },
      ],
    },
    {
      ...base,
      id: 2,
      fullName: "Ứng viên không kinh nghiệm",
      bestExperience: null,
    },
  ]);
  expect(screen.getByText("Quê quán")).toBeVisible();
  expect(screen.getByText("Điểm: 1")).toBeVisible();
  expect(screen.queryByText(/140|1,4/)).toBeNull();
  expect(screen.getByText("Khớp qua người tham chiếu")).toBeVisible();
  expect(screen.getByText(/Giám đốc minh họa/)).toBeVisible();
  expect(screen.getByText(/Chưa có thông tin/)).toBeVisible();
});
it("highlights snippet keywords without rendering HTML", () => {
  const html = "<img src=x onerror=alert(1)> kinh nghiệm (C++)";
  renderRows(
    [
      {
        ...base,
        matches: [
          {
            criterion: "FREE_TEXT",
            kind: "SUMMARY",
            score: 0.8,
            value: html,
            evidence,
          },
        ],
      },
    ],
    ["C++", "(", "kinh"],
  );
  const snippet = document.querySelector(".search-v2__snippet")!;
  expect(snippet.querySelector("img")).toBeNull();
  expect(snippet).toHaveTextContent(html);
  expect(
    [...snippet.querySelectorAll("mark")].map((m) => m.textContent),
  ).toEqual(expect.arrayContaining(["kinh", "C++"]));
  expect(highlightParts("abc", [])).toEqual([{ text: "abc", hit: false }]);
});
it("groups provinces, finds BRVT by alias and sends the code", async () => {
  const requests: Record<string, unknown>[] = [];
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json(filterOptions),
    ),
    http.post("/api/candidates/search/v2", async ({ request }) => {
      requests.push((await request.json()) as Record<string, unknown>);
      return HttpResponse.json(searchV2Page);
    }),
  );
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const router = createMemoryRouter(
    [{ path: "/search", element: <SearchPage /> }],
    { initialEntries: ["/search"] },
  );
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  const user = userEvent.setup();
  const toggle = await screen.findByRole("button", {
    name: "Chọn tỉnh/TP (0)",
  });
  expect(toggle).toHaveAttribute("aria-expanded", "false");
  await user.click(toggle);
  expect(toggle).toHaveAttribute("aria-expanded", "true");
  expect(
    screen.getByRole("group", { name: /^Tỉnh\/thành hiện hành \(\d+\)$/ }),
  ).toBeVisible();
  expect(
    screen.getByRole("group", { name: /^Tỉnh cũ trước sáp nhập \(\d+\)$/ }),
  ).toBeVisible();
  await user.type(screen.getByLabelText("Tìm tỉnh/TP"), "BRVT");
  expect(
    screen.queryByRole("group", { name: /^Tỉnh\/thành hiện hành/ }),
  ).toBeNull();
  const former = screen.getByRole("group", {
    name: /^Tỉnh cũ trước sáp nhập \(\d+\)$/,
  });
  await user.click(within(former).getByLabelText("Bà Rịa - Vũng Tàu"));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({
      filters: { provinces: ["ba ria - vung tau"] },
    }),
  );
});
function mountPage() {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const router = createMemoryRouter(
    [{ path: "/search", element: <SearchPage /> }],
    { initialEntries: ["/search"] },
  );
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return userEvent.setup();
}
it("parses backend-shaped about and reference evidence", () => {
  const match = (kind: string, field: string) => ({
    criterion: "FREE_TEXT",
    kind,
    score: 0.8,
    value: "đoạn minh họa",
    evidence: { ...evidence, field },
  });
  const rows = page([
    {
      ...base,
      province: { code: null, name: null, source: "LOCATION" },
      matches: [
        match("SUMMARY", "SUMMARY"),
        match("OBJECTIVE", "OBJECTIVE"),
        match("REFERENCE", "REFERENCE_TITLE"),
      ],
    },
  ]);
  expect(rows[0].matches).toHaveLength(3);
});
it("highlights accent-insensitively and ignores one-letter words", () => {
  const parts = highlightParts("Làm kế toán tổng hợp", ["ke toan", "a"]);
  expect(parts.filter((p) => p.hit).map((p) => p.text)).toEqual(["kế", "toán"]);
  expect(parts.map((p) => p.text).join("")).toBe("Làm kế toán tổng hợp");
});
it("closes the province panel with Escape and returns focus", async () => {
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json(filterOptions),
    ),
  );
  const user = mountPage();
  const toggle = await screen.findByRole("button", {
    name: "Chọn tỉnh/TP (0)",
  });
  await user.click(toggle);
  await user.click(screen.getByLabelText("Tìm tỉnh/TP"));
  await user.keyboard("{Escape}");
  expect(toggle).toHaveAttribute("aria-expanded", "false");
  expect(toggle).toHaveFocus();
  expect(
    document.getElementById(toggle.getAttribute("aria-controls")!),
  ).toBeTruthy();
});
it("keeps a selected province after the search hides it", async () => {
  const requests: Record<string, unknown>[] = [];
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json(filterOptions),
    ),
    http.post("/api/candidates/search/v2", async ({ request }) => {
      requests.push((await request.json()) as Record<string, unknown>);
      return HttpResponse.json(searchV2Page);
    }),
  );
  const user = mountPage();
  await user.click(await screen.findByRole("button", { name: /Chọn tỉnh/ }));
  await user.click(screen.getByLabelText("Hà Nội"));
  await user.type(screen.getByLabelText("Tìm tỉnh/TP"), "BRVT");
  expect(screen.getByRole("button", { name: "Bỏ chọn Hà Nội" })).toBeVisible();
  await user.click(screen.getByLabelText("Bà Rịa - Vũng Tàu"));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({
      filters: { provinces: ["ha noi", "ba ria - vung tau"] },
    }),
  );
});
it("restarts from the first page after a rejected cursor", async () => {
  const requests: Record<string, unknown>[] = [];
  let rejected = false;
  server.use(
    http.post("/api/candidates/search/v2", async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>;
      requests.push(body);
      if (body.cursor && !rejected) {
        rejected = true;
        return HttpResponse.json(
          {
            code: "VALIDATION_ERROR",
            message: "Invalid cursor",
            correlationId: null,
            details: [{ field: "cursor", message: "Invalid cursor" }],
          },
          { status: 400 },
        );
      }
      return HttpResponse.json(
        body.cursor
          ? { ...searchV2Page, nextCursor: null, hasNext: false }
          : { ...searchV2Page, nextCursor: "fresh-cursor" },
      );
    }),
  );
  const user = mountPage();
  await user.click(await screen.findByLabelText("Nam", { exact: true }));
  await user.click(await screen.findByRole("button", { name: "Xem thêm" }));
  await user.click(
    await screen.findByRole("button", { name: "Tải lại từ đầu" }),
  );
  await waitFor(() =>
    expect(requests.filter((r) => r.cursor === null)).toHaveLength(2),
  );
  await user.click(await screen.findByRole("button", { name: "Xem thêm" }));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({ cursor: "fresh-cursor" }),
  );
  await waitFor(() =>
    expect(screen.queryByRole("button", { name: "Tải lại từ đầu" })).toBeNull(),
  );
});
it("hides the province line when name and code are both missing", () => {
  renderRows([
    { ...base, province: { code: null, name: null, source: "HOMETOWN" } },
  ]);
  expect(screen.queryByText("Quê quán")).toBeNull();
});
it("ignores lone combining marks and emoji when highlighting", () => {
  const nfd = "ke\u0301 toa\u0301n";
  const parts = highlightParts(nfd, ["ke toan"]);
  expect(parts.map((p) => p.text).join("")).toBe(nfd.normalize("NFC"));
  expect(parts.filter((p) => p.hit).map((p) => p.text)).toEqual(["ké", "toán"]);
  const emoji = highlightParts("😀 kế toán", ["toan"]);
  expect(emoji.filter((p) => p.hit).map((p) => p.text)).toEqual(["toán"]);
  expect(highlightParts("a\u0301", ["\u0301\u0301"])).toEqual([
    { text: "á", hit: false },
  ]);
});
it("shows the partial group after equivalent with matched and missing kinds", () => {
  renderRows([
    { ...base, id: 1, fullName: "Synthetic Một", group: "EQUIVALENT" },
    {
      ...base,
      id: 2,
      fullName: "Synthetic Hai",
      group: "PARTIAL",
      matchedKinds: ["TITLE", "PRODUCT"],
      missingKinds: ["COMPANY"],
      matches: [
        {
          criterion: "COMPANY",
          kind: "COMPANY_NAME_FAMILY",
          score: 1,
          value: 22,
          evidence: { ...evidence, field: "COMPANY" },
        },
      ],
    },
  ]);
  const titles = screen.getAllByRole("heading", { level: 3 });
  expect(titles.map((h) => h.textContent?.replace(/\s*\(.*$/, ""))).toEqual([
    "Khớp đúng",
    "Tương đương",
    "Khớp một phần",
    "Chưa rõ",
  ]);
  const partial = screen.getByRole("region", { name: "Khớp một phần" });
  expect(
    within(partial).getByText("Khớp: Chức danh, Sản phẩm · Thiếu: Công ty"),
  ).toBeVisible();
  expect(within(partial).getByText("Cùng họ công ty (theo tên)")).toBeVisible();
});
it("keeps older servers working without the partial breakdown", () => {
  const [row] = page([{ ...base, id: 3 }]);
  expect(row.matchedKinds).toEqual([]);
  expect(row.missingKinds).toEqual([]);
});
it("does not create a chip when Enter confirms an IME composition", async () => {
  let parsed = 0;
  server.use(
    http.post("/api/candidates/search/v2/parse", () => {
      parsed += 1;
      return HttpResponse.json({ chips: [], truncated: false });
    }),
  );
  const user = mountPage();
  const input = await screen.findByRole("combobox", {
    name: "Điều kiện tìm kiếm",
  });
  await user.type(input, "tieng");
  fireEvent.keyDown(input, { key: "Enter", keyCode: 229, isComposing: true });
  await new Promise((resolve) => setTimeout(resolve, 50));
  expect(parsed).toBe(0);
  expect(input).toHaveValue("tieng");
});
it("sends NFC text and keeps typed text locally between keys", async () => {
  const bodies: string[] = [];
  server.use(
    http.post("/api/candidates/search/v2/suggest", async ({ request }) => {
      bodies.push(JSON.stringify(await request.json()));
      return HttpResponse.json([]);
    }),
  );
  const user = mountPage();
  const input = await screen.findByRole("combobox", {
    name: "Điều kiện tìm kiếm",
  });
  const nfd = "ke\u0301 toa\u0301n";
  fireEvent.change(input, { target: { value: nfd } });
  expect(input).toHaveValue(nfd);
  await waitFor(() => expect(bodies.length).toBeGreaterThan(0));
  expect(nfd.normalize("NFC")).toBe("ké toán");
  expect(bodies.at(-1)).toContain("ké toán");
  expect(bodies.at(-1)).not.toContain("\u0301");
  await user.clear(input);
  await user.type(input, "ke toan");
  await waitFor(() => expect(bodies.at(-1)).toContain("ke toan"));
});
it("clears provinces, closes on outside click and moves with arrow keys", async () => {
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json(filterOptions),
    ),
  );
  const user = mountPage();
  const toggle = await screen.findByRole("button", { name: /Chọn tỉnh/ });
  await user.click(toggle);
  expect(screen.getByLabelText("Tìm tỉnh/TP")).toHaveFocus();
  await user.keyboard("{ArrowDown}");
  expect(screen.getByLabelText("Hà Nội")).toHaveFocus();
  await user.keyboard(" ");
  expect(screen.getByText("Đã chọn 1")).toBeVisible();
  await user.click(screen.getByRole("button", { name: "Bỏ chọn" }));
  expect(screen.getByText("Đã chọn 0")).toBeVisible();
  await user.click(document.body);
  expect(toggle).toHaveAttribute("aria-expanded", "false");
});
