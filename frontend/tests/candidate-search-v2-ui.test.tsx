import { render, screen, waitFor, within } from "@testing-library/react";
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
import { SearchV2Results } from "../src/features/candidates/search-v2-results";
import { highlightParts } from "../src/features/candidates/search-v2-snippet";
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
  expect(screen.getByRole("group", { name: "Tỉnh hiện hành" })).toBeVisible();
  expect(
    screen.getByRole("group", { name: "Tỉnh cũ (trước sáp nhập)" }),
  ).toBeVisible();
  await user.type(screen.getByLabelText("Tìm tỉnh/TP"), "BRVT");
  expect(screen.queryByRole("group", { name: "Tỉnh hiện hành" })).toBeNull();
  const former = screen.getByRole("group", {
    name: "Tỉnh cũ (trước sáp nhập)",
  });
  await user.click(within(former).getByLabelText("Bà Rịa - Vũng Tàu"));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({
      filters: { provinces: ["ba ria - vung tau"] },
    }),
  );
});
