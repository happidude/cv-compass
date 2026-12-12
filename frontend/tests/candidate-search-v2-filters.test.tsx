import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterAll, afterEach, beforeAll, expect, it } from "vitest";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { SearchPage } from "../src/features/candidates/search-page";
import {
  birthYearError,
  emptyFilters,
  languageName,
  matchingProvinces,
} from "../src/features/candidates/search-v2-filters";
import { resetPostCsrf } from "../src/shared/http";
import { searchV2Handlers } from "../src/mocks/search-v2";
import { filterOptions, groupedPage } from "./fixtures/search-v2";

const server = setupServer(...searchV2Handlers);
let client: QueryClient;
beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => {
  server.resetHandlers();
  resetPostCsrf();
  client?.clear();
});
afterAll(() => server.close());
function setup() {
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json(filterOptions),
    ),
  );
  client = new QueryClient({
    defaultOptions: { queries: { retry: false, gcTime: Infinity } },
  });
  const router = createMemoryRouter(
    [
      { path: "/search", element: <SearchPage /> },
      { path: "/candidates/:id", element: <p>Hồ sơ đích</p> },
    ],
    { initialEntries: ["/search"] },
  );
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { router, user: userEvent.setup() };
}
it("folds old province names and aliases to the active province", () => {
  expect(matchingProvinces(filterOptions, "binh duong")).toEqual([
    filterOptions.provinces[1],
  ]);
  expect(matchingProvinces(filterOptions, "TPHCM")).toHaveLength(1);
  expect(matchingProvinces(filterOptions, "ha noi")[0].code).toBe("ha noi");
});
it("validates birth year boundaries and ordering", () => {
  for (const from of ["1899", "2027", "2000.5", "abcd"])
    expect(birthYearError({ ...emptyFilters, from }, 2026)).toContain(
      "1900 đến 2026",
    );
  expect(
    birthYearError({ ...emptyFilters, from: "2000", to: "1999" }, 2026),
  ).toContain("nhỏ hơn hoặc bằng");
  expect(
    birthYearError({ ...emptyFilters, from: "1900", to: "2026" }, 2026),
  ).toBe("");
  expect(birthYearError({ ...emptyFilters, to: "2000" }, 2026)).toBe("");
});
it("searches immediately with multiple filters, rejects invalid years and restores history", async () => {
  const requests: Record<string, unknown>[] = [];
  server.use(
    http.post("/api/candidates/search/v2", async ({ request }) => {
      requests.push((await request.json()) as Record<string, unknown>);
      return HttpResponse.json(groupedPage);
    }),
  );
  const { user, router } = setup();
  await user.click(await screen.findByText("Chọn tỉnh/TP (0)"));
  await user.type(screen.getByLabelText("Tìm tỉnh/TP"), "binh duong");
  await user.click(screen.getByLabelText("Thành phố Hồ Chí Minh"));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({
      filters: { provinces: ["ho chi minh"] },
    }),
  );
  await user.clear(screen.getByLabelText("Tìm tỉnh/TP"));
  await user.click(screen.getByLabelText("Hà Nội"));
  await user.click(screen.getByLabelText("Nam", { exact: true }));
  await user.click(screen.getByLabelText("Tiếng Anh", { exact: true }));
  await user.click(screen.getByLabelText("Tiếng Pháp", { exact: true }));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({
      filters: {
        provinces: ["ho chi minh", "ha noi"],
        gender: "MALE",
        languages: ["en", "fr"],
      },
    }),
  );
  await user.click(screen.getByRole("radio", { name: "Không lọc" }));
  await waitFor(() =>
    expect(requests.at(-1)?.filters as object).not.toHaveProperty("gender"),
  );
  const count = requests.length;
  await user.type(screen.getByLabelText("Năm sinh từ"), "1899");
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "Năm sinh phải là số nguyên",
  );
  expect(requests).toHaveLength(count);
  await user.clear(screen.getByLabelText("Năm sinh từ"));
  await user.type(screen.getByLabelText("Năm sinh từ"), "1990");
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({
      filters: { birthYear: { from: 1990 } },
    }),
  );
  await user.click(screen.getByLabelText("Nữ", { exact: true }));
  await waitFor(() =>
    expect(requests.at(-1)).toMatchObject({ filters: { gender: "FEMALE" } }),
  );
  await act(() => router.navigate(-1));
  expect(screen.getByLabelText("Nữ", { exact: true })).not.toBeChecked();
  expect(screen.getByLabelText("Năm sinh từ")).toHaveValue("1990");
  expect(router.state.location.pathname + router.state.location.search).toBe(
    "/search",
  );
});
it("groups loaded rows, shows reasons, missing fields and AI, loads more and carries evidence references", async () => {
  const requests: Record<string, unknown>[] = [];
  server.use(
    http.post("/api/candidates/search/v2", async ({ request }) => {
      const body = (await request.json()) as Record<string, unknown>;
      requests.push(body);
      return HttpResponse.json(
        body.cursor
          ? {
              ...groupedPage,
              content: [
                {
                  ...groupedPage.content[0],
                  id: 4,
                  fullName: "Ứng viên tiếp theo",
                },
              ],
              hasNext: false,
              nextCursor: null,
            }
          : groupedPage,
      );
    }),
  );
  const { user, router } = setup();
  await user.click(await screen.findByLabelText("Nam", { exact: true }));
  await screen.findByRole("link", { name: "Ứng viên tổng hợp A" });
  expect(
    screen
      .getAllByRole("region")
      .map((region) => region.getAttribute("aria-label")),
    // "Khớp một phần" was added between Tương đương and Chưa rõ on purpose.
  ).toEqual(["Khớp đúng", "Tương đương", "Khớp một phần", "Chưa rõ"]);
  for (const text of [
    "Công ty: qua tập đoàn mẹ",
    "Sản phẩm: gần đúng 0,86",
    "Chức danh: tương đương",
    "Thiếu: năm sinh, tỉnh",
    "AI đề xuất",
    "Hiện tại",
  ])
    expect(screen.getByText(text)).toBeVisible();
  expect(
    within(screen.getByRole("region", { name: "Khớp đúng" })).getByText(
      /Thành phố Hồ Chí Minh/,
    ),
  ).toBeVisible();
  expect(
    within(screen.getByRole("region", { name: "Khớp đúng" })).getByText(
      /Vị trí tốt nhất:/,
    ),
  ).toHaveTextContent(
    "Quản lý minh họa @ Công ty minh họa (Tập đoàn tổng hợp) · 01/2020 – Chưa rõ",
  );
  await user.click(screen.getByRole("button", { name: "Xem thêm" }));
  await screen.findByRole("link", { name: "Ứng viên tiếp theo" });
  expect(requests.at(-1)).toMatchObject({
    cursor: "synthetic-cursor",
    filters: { gender: "MALE" },
  });
  expect(
    within(screen.getByRole("region", { name: "Khớp đúng" })).getByRole(
      "heading",
    ),
  ).toHaveTextContent("2 đã tải");
  expect(screen.queryByRole("button", { name: "Xem thêm" })).toBeNull();
  await user.click(screen.getAllByRole("link", { name: /Xem trích đoạn/ })[0]);
  expect(router.state.location.state.searchEvidence).toMatchObject({
    experienceId: "11111111-1111-4111-8111-111111111111",
    documentId: "2",
  });
});
it("renders safe Vietnamese field errors for a 400 response", async () => {
  server.use(
    http.post("/api/candidates/search/v2", () =>
      HttpResponse.json(
        {
          code: "VALIDATION_ERROR",
          message: "private server text",
          correlationId: null,
          details: [
            {
              field: "filters.provinces[0]",
              message: "private submitted value",
            },
          ],
        },
        { status: 400 },
      ),
    ),
  );
  const { user } = setup();
  await user.click(await screen.findByLabelText("Nam", { exact: true }));
  expect(
    await screen.findByText(/Tỉnh\/TP: giá trị chưa hợp lệ/),
  ).toBeVisible();
  expect(screen.queryByText(/private/)).toBeNull();
});

it("replaces partial birth years so Back does not traverse individual keystrokes", async () => {
  const { user, router } = setup();
  await user.click(await screen.findByRole("radio", { name: "Nam" }));
  const beforeTyping = router.state.location.key;
  await user.type(screen.getByLabelText("Năm sinh từ"), "1990");
  const committed = router.state.location.key;
  expect(committed).not.toBe(beforeTyping);
  await act(() => router.navigate(-1));
  expect(screen.getByLabelText("Năm sinh từ")).toHaveValue("199");
  await act(() => router.navigate(-1));
  expect(screen.getByLabelText("Năm sinh từ")).toHaveValue("");
  expect(screen.getByRole("radio", { name: "Không lọc" })).toBeChecked();
});
it("shows an options refetch error near the filters and retries", async () => {
  const { user } = setup();
  await screen.findByRole("radiogroup", { name: "Giới tính" });
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json({ code: "VALIDATION_ERROR" }, { status: 400 }),
    ),
  );
  await act(() =>
    client.invalidateQueries({ queryKey: ["candidate-search-v2-options"] }),
  );
  expect(await screen.findByRole("alert")).toBeVisible();
  server.use(
    http.get("/api/candidates/search/v2/options", () =>
      HttpResponse.json(filterOptions),
    ),
  );
  await user.click(screen.getByRole("button", { name: "Thử lại" }));
  await waitFor(() => expect(screen.queryByRole("alert")).toBeNull());
});

it("saves filter changes while an oversized restored free-text chip blocks search", async () => {
  let searches = 0;
  server.use(
    http.post("/api/candidates/search/v2", () => {
      searches++;
      return HttpResponse.json(groupedPage);
    }),
  );
  const { user, router } = setup();
  await screen.findByRole("radiogroup");
  await act(() =>
    router.navigate("/search", {
      state: {
        searchV2: {
          filters: emptyFilters,
          chips: [{ type: "FREE_TEXT", text: "a".repeat(101) }],
          text: "",
          person: false,
          personText: "",
          equivalent: true,
          includeGroup: true,
          request: null,
          cursors: [null],
        },
      },
    }),
  );
  await user.click(screen.getByRole("radio", { name: "Nam" }));
  expect(screen.getByRole("radio", { name: "Nam" })).toBeChecked();
  expect(router.state.location.state.searchV2.filters.gender).toBe("MALE");
  expect(searches).toBe(0);
});
it("shows Vietnamese language names and falls back to the code", () => {
  expect(languageName("en")).toBe("Tiếng Anh");
  expect(languageName("EN ")).toBe("Tiếng Anh");
  expect(languageName("vi")).toBe("Tiếng Việt");
  expect(languageName("xx")).toBe("xx");
  expect(languageName("en", "en")).toBe("Tiếng Anh");
  expect(languageName("en", "")).toBe("Tiếng Anh");
  expect(languageName("en", "English")).toBe("English");
  expect(languageName("xx", "Xx lang")).toBe("Xx lang");
});
it("groups filters under a heading with titled fieldsets", async () => {
  setup();
  expect(await screen.findByRole("heading", { name: "Bộ lọc" })).toBeVisible();
  for (const name of ["Tỉnh/TP", "Năm sinh", "Ngôn ngữ"])
    expect(await screen.findByRole("group", { name })).toBeVisible();
  expect(screen.getByRole("radiogroup", { name: "Giới tính" })).toBeVisible();
  expect(screen.getByLabelText("Tiếng Anh")).toBeVisible();
});
it("closes the province popover when Tab moves focus out of the control", async () => {
  const { user } = setup();
  const toggle = await screen.findByRole("button", { name: /Chọn tỉnh\/TP/ });
  await user.click(toggle);
  expect(toggle).toHaveAttribute("aria-expanded", "true");
  const panel = screen.getByRole("dialog", { name: "Tỉnh/TP" });
  for (let i = 0; i < 80 && panel.contains(document.activeElement); i += 1)
    await user.tab();
  expect(panel.contains(document.activeElement)).toBe(false);
  expect(toggle).toHaveAttribute("aria-expanded", "false");
});
