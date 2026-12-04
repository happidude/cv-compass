import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterAll, afterEach, beforeAll, describe, expect, it } from "vitest";
import { http, HttpResponse, delay } from "msw";
import { setupServer } from "msw/node";
import { SearchPage } from "../src/features/candidates/search-page";
import { resetPostCsrf } from "../src/shared/http";
import { candidateHandlers } from "../src/mocks/candidates";
import {
  searchV2Handlers,
  searchV2Page,
  searchV2Parsed,
  searchV2Suggestions,
  searchV2Options,
} from "../src/mocks/search-v2";
import {
  v2OptionsSchema,
  v2ParseSchema,
  v2PersonSchema,
  v2SearchSchema,
  v2SuggestSchema,
} from "../src/features/candidates/schema";

const server = setupServer(...searchV2Handlers, ...candidateHandlers);
const clients: QueryClient[] = [];
beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => {
  resetPostCsrf();
  server.resetHandlers();
  for (const client of clients.splice(0)) client.clear();
});
afterAll(() => server.close());
function renderPage(url = "/search") {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, gcTime: Infinity } },
  });
  clients.push(client);
  const router = createMemoryRouter(
    [{ path: "/search", element: <SearchPage /> }],
    { initialEntries: [url] },
  );
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { router, user: userEvent.setup() };
}
const input = () =>
  screen.getByRole("combobox", { name: "Điều kiện tìm kiếm" });
const chips = () =>
  within(screen.getByRole("list", { name: "Điều kiện đã chọn" }));
async function ready() {
  await screen.findByLabelText("Tìm theo thông tin cá nhân");
}
function recordSearch() {
  const bodies: Record<string, unknown>[] = [];
  server.use(
    http.post("/api/candidates/search/v2", async ({ request }) => {
      bodies.push((await request.json()) as Record<string, unknown>);
      expect(new URL(request.url).search).toBe("");
      expect(request.headers.get("X-CSRF-TOKEN")).toBe("synthetic");
      return HttpResponse.json(searchV2Page);
    }),
  );
  return bodies;
}
async function parse(user: ReturnType<typeof userEvent.setup>) {
  await user.type(input(), "câu tổng hợp{Enter}");
  await waitFor(() => expect(chips().getAllByRole("listitem")).toHaveLength(7));
}

describe("Search v2 S5a", () => {
  it("keeps D4a when options returns 404", async () => {
    server.use(
      http.get(
        "/api/candidates/search/v2/options",
        () => new HttpResponse(null, { status: 404 }),
      ),
    );
    const { user } = renderPage();
    await screen.findByRole("button", { name: /^Nhóm nghề/ });
    await user.type(screen.getByLabelText("Từ khóa"), "synthetic{Enter}");
    await screen.findByRole("link", { name: "Synthetic An Nguyen" });
    expect(screen.queryByLabelText("Tìm theo thông tin cá nhân")).toBeNull();
  });

  it("shows a safe options error instead of using D4a on non-404 failures", async () => {
    server.use(
      http.get("/api/candidates/search/v2/options", () =>
        HttpResponse.json(
          {
            code: "VALIDATION_ERROR",
            message: "synthetic raw error",
            correlationId: null,
            details: [],
          },
          { status: 400 },
        ),
      ),
    );
    renderPage();
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Dữ liệu gửi chưa hợp lệ.",
    );
    expect(screen.queryByLabelText("Từ khóa")).toBeNull();
    expect(screen.queryByText("synthetic raw error")).toBeNull();
  });

  it("ignores a late parse after the user changes their draft", async () => {
    let release = () => {};
    const pending = new Promise<void>((resolve) => {
      release = resolve;
    });
    server.use(
      http.post("/api/candidates/search/v2/parse", async () => {
        await pending;
        return HttpResponse.json(searchV2Parsed);
      }),
    );
    const { user } = renderPage();
    await ready();
    await user.type(input(), "before{Enter}");
    try {
      await user.type(input(), " after");
    } finally {
      release();
    }
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "Tìm kiếm" })).toBeEnabled(),
    );
    expect(input()).toHaveValue("before after");
    expect(chips().queryAllByRole("listitem")).toHaveLength(0);
  });

  it("debounces POST suggestions and supports arrows, Escape, Enter selection without searching", async () => {
    const requested: string[] = [];
    const searches = recordSearch();
    server.use(
      http.post("/api/candidates/search/v2/suggest", async ({ request }) => {
        requested.push(((await request.json()) as { text: string }).text);
        expect(new URL(request.url).search).toBe("");
        return HttpResponse.json(searchV2Suggestions);
      }),
    );
    const { user, router } = renderPage();
    await ready();
    await user.type(input(), "m");
    await act(() => delay(250));
    expect(requested).toEqual([]);
    await user.type(input(), "inh");
    expect(requested).toEqual([]);
    const list = await screen.findByRole("listbox");
    expect(requested).toEqual(["minh"]);
    expect(within(list).getAllByRole("option")[1]).toHaveTextContent(
      "Công ty: Công ty minh họa · 5 ứng viên · Tập đoàn mẹ: Tập đoàn tổng hợp",
    );
    await user.keyboard("{ArrowUp}");
    expect(input()).toHaveAttribute(
      "aria-activedescendant",
      within(list).getAllByRole("option")[3].id,
    );
    await user.keyboard("{Escape}");
    expect(input()).toHaveAttribute("aria-expanded", "false");
    await user.keyboard("{ArrowDown}{ArrowDown}");
    const selected = screen.getAllByRole("option")[1];
    expect(selected).toHaveAttribute("aria-selected", "true");
    expect(input()).toHaveAttribute("aria-controls", list.id);
    await user.keyboard("{Enter}");
    expect(chips().getByText("Công ty: Công ty minh họa")).toBeVisible();
    expect(input()).toHaveValue("");
    expect(searches).toHaveLength(0);
    expect(router.state.location.search).toBe("");
    await user.click(screen.getByRole("button", { name: "Tìm kiếm" }));
    await waitFor(() => expect(searches).toHaveLength(1));
    expect(searches[0]).toMatchObject({
      position: { companies: { ids: [22], includeGroup: true } },
    });
  });

  it("parses every chip type, resolves ambiguous and suggested chips, and searches on chip changes", async () => {
    const searches = recordSearch();
    const { user, router } = renderPage();
    await ready();
    await parse(user);
    expect(searches).toHaveLength(0);
    for (const label of [
      "Chức danh: Quản lý minh họa",
      "Công ty: Công ty minh họa",
      "Sản phẩm: Sản phẩm tổng hợp",
      "Lĩnh vực: Hàng tiêu dùng",
      "Chữ tự do: chữ tự do",
    ])
      expect(chips().getByText(label)).toBeVisible();
    await user.click(
      chips().getByRole("button", { name: "Công ty: Công ty tổng hợp" }),
    );
    expect(searches).toHaveLength(0);
    expect(
      screen.getAllByText("Chọn loại cho gần đúng").length,
    ).toBeGreaterThan(0);
    await user.click(
      chips().getByRole("button", { name: "Có phải Sản phẩm gần đúng?" }),
    );
    await waitFor(() => expect(searches).toHaveLength(1));
    await user.click(chips().getByRole("button", { name: "Tương đương" }));
    await waitFor(() => expect(searches).toHaveLength(2));
    expect(searches.at(-1)).toMatchObject({
      position: {
        titles: { equivalent: false },
        companies: { ids: [22, 23] },
        products: {
          domains: ["FMCG"],
          text: ["Sản phẩm tổng hợp", "Sản phẩm gần đúng"],
        },
        freeText: ["chữ tự do"],
      },
    });
    await user.click(
      chips().getAllByRole("button", { name: "Gồm công ty con" })[0],
    );
    await waitFor(() => expect(searches).toHaveLength(3));
    expect(searches.at(-1)).toMatchObject({
      position: { companies: { includeGroup: false } },
    });
    expect(
      chips()
        .getAllByRole("button", { name: "Gồm công ty con" })
        .every((button) => button.getAttribute("aria-pressed") === "false"),
    ).toBe(true);
    await user.click(chips().getByRole("button", { name: "Xóa chữ tự do" }));
    await waitFor(() => expect(searches).toHaveLength(4));
    expect(searches.at(-1)).toMatchObject({ position: { freeText: [] } });
    expect(router.state.location.pathname + router.state.location.search).toBe(
      "/search",
    );
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    expect(screen.getByText(/Nhóm: Khớp chính xác/)).toHaveTextContent(
      "Điểm: 0,75",
    );
    expect(screen.getByText(/Vị trí tốt nhất:/)).toHaveTextContent(
      "Quản lý minh họa · Công ty minh họa",
    );
  });

  it("restores draft, chips, toggles and pagination with Back/Forward without putting text in URL", async () => {
    const { user, router } = renderPage("/search?q=discard");
    await ready();
    await user.type(input(), "private phrase{Enter}");
    await waitFor(() =>
      expect(chips().getAllByRole("listitem")).toHaveLength(7),
    );
    await user.click(
      chips().getByRole("button", { name: "Công ty: Công ty tổng hợp" }),
    );
    await user.click(
      chips().getByRole("button", { name: "Có phải Sản phẩm gần đúng?" }),
    );
    await user.click(chips().getByRole("button", { name: "Tương đương" }));
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    await user.type(input(), "pending text");
    await user.click(screen.getByRole("button", { name: "Xem thêm" }));
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp tiếp theo" });
    expect(router.state.location.state.searchV2.cursors).toEqual([
      null,
      "synthetic-cursor",
    ]);
    await act(() => router.navigate(-1));
    expect(input()).toHaveValue("pending text");
    expect(router.state.location.state.searchV2.cursors).toEqual([null]);
    expect(
      screen.queryByRole("link", { name: "Hồ sơ tổng hợp tiếp theo" }),
    ).toBeNull();
    await act(() => router.navigate(1));
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp tiếp theo" });
    await user.click(chips().getByRole("button", { name: "Xóa chữ tự do" }));
    expect(chips().queryByText("Chữ tự do: chữ tự do")).toBeNull();
    await act(() => router.navigate(-1));
    expect(chips().getByText("Chữ tự do: chữ tự do")).toBeVisible();
    expect(
      chips().getByRole("button", { name: "Tương đương" }),
    ).toHaveAttribute("aria-pressed", "false");
    expect(router.state.location.pathname + router.state.location.search).toBe(
      "/search",
    );
  });

  it("person mode sends personal text only in the POST body and renders a simple list", async () => {
    const calls: unknown[] = [];
    server.use(
      http.post("/api/candidates/search/v2/person", async ({ request }) => {
        calls.push(await request.json());
        expect(new URL(request.url).search).toBe("");
        return HttpResponse.json({
          mode: "EMAIL",
          content: [
            {
              id: 123,
              fullName: "Hồ sơ tổng hợp minh họa",
              bestTitle: null,
              bestCompany: null,
            },
          ],
        });
      }),
    );
    const { user, router } = renderPage();
    await ready();
    await user.click(screen.getByLabelText("Tìm theo thông tin cá nhân"));
    await user.type(
      screen.getByRole("textbox", { name: "Tên / SĐT / email" }),
      "synthetic@example.invalid",
    );
    await act(() => delay(250));
    expect(calls).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: "Tìm kiếm" }));
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    expect(calls).toEqual([{ text: "synthetic@example.invalid" }]);
    expect(screen.queryByText(/Điểm:/)).toBeNull();
    expect(router.state.location.search).toBe("");
  });

  it("caps accumulated chips at ten and gives guidance after removing the final condition", async () => {
    server.use(
      http.post("/api/candidates/search/v2/parse", () =>
        HttpResponse.json({
          chips: Array.from({ length: 11 }, (_, i) => ({
            type: "FREE_TEXT",
            text: `synthetic ${i}`,
          })),
          truncated: true,
        }),
      ),
    );
    const { user } = renderPage();
    await ready();
    await user.type(input(), "many{Enter}");
    await waitFor(() =>
      expect(chips().getAllByRole("listitem")).toHaveLength(10),
    );
    expect(screen.getByRole("status")).toHaveTextContent("giới hạn 10 chip");
    await user.type(input(), "extra{Enter}");
    expect(screen.getByRole("status")).toHaveTextContent(
      "Đã đạt tối đa 10 chip",
    );
    for (let i = 0; i < 10; i++)
      await user.click(
        chips().getByRole("button", { name: `Xóa synthetic ${i}` }),
      );
    expect(
      screen.getByText("Nhập từ khóa hoặc chọn bộ lọc để tìm ứng viên"),
    ).toBeVisible();
  });

  it("renders only Loading while capability detection is pending", async () => {
    let release = () => {};
    const pending = new Promise<void>((resolve) => {
      release = resolve;
    });
    let legacyCalls = 0;
    server.use(
      http.get("/api/candidates/search/v2/options", async () => {
        await pending;
        return HttpResponse.json(searchV2Options);
      }),
      http.get("/api/candidates/search/options", () => {
        legacyCalls++;
        return HttpResponse.json({});
      }),
      http.get("/api/candidates/search", () => {
        legacyCalls++;
        return HttpResponse.json({});
      }),
    );
    renderPage("/search?q=synthetic");
    try {
      expect(screen.getByRole("status")).toHaveTextContent("Đang tải dữ liệu");
      expect(screen.queryByRole("search")).toBeNull();
      expect(screen.queryByLabelText("Từ khóa")).toBeNull();
      await act(() => delay(50));
      expect(legacyCalls).toBe(0);
    } finally {
      release();
    }
    await ready();
    expect(legacyCalls).toBe(0);
  });

  it("suggests only the final draft in each typing burst and reuses CSRF across requests", async () => {
    let tokens = 0;
    const requested: string[] = [];
    server.use(
      http.get("/api/auth/csrf", () => {
        tokens++;
        return HttpResponse.json({
          token: "synthetic",
          headerName: "X-CSRF-TOKEN",
        });
      }),
      http.post("/api/candidates/search/v2/suggest", async ({ request }) => {
        requested.push(((await request.json()) as { text: string }).text);
        return HttpResponse.json(searchV2Suggestions);
      }),
    );
    const { user } = renderPage();
    await ready();
    await user.type(input(), "minh");
    expect(requested).toEqual([]);
    await screen.findByRole("listbox");
    expect(requested).toEqual(["minh"]);
    await user.type(input(), " họa");
    await screen.findByRole("listbox");
    expect(requested).toEqual(["minh", "minh họa"]);
    await user.click(screen.getAllByRole("option")[0]);
    await user.click(screen.getByRole("button", { name: "Tìm kiếm" }));
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    expect(tokens).toBe(1);
  });

  it("marks unapplied chips and previous results, then searches current chips with empty Enter", async () => {
    const searches = recordSearch();
    server.use(
      http.post("/api/candidates/search/v2/parse", () =>
        HttpResponse.json({
          chips: [{ type: "FREE_TEXT", text: "mới" }],
          truncated: false,
        }),
      ),
    );
    const { user } = renderPage();
    await ready();
    await user.type(input(), "minh");
    await user.click((await screen.findAllByRole("option"))[0]);
    expect(
      screen.getByText("Điều kiện thay đổi — bấm Tìm để áp dụng"),
    ).toBeVisible();
    expect(searches).toHaveLength(0);
    expect(input()).toHaveClass("input");
    expect(
      screen.getByRole("listbox", { hidden: true }).closest("label"),
    ).toBeNull();
    await user.click(screen.getByRole("button", { name: "Tìm kiếm" }));
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    expect(
      screen.queryByText("Điều kiện thay đổi — bấm Tìm để áp dụng"),
    ).toBeNull();
    await user.type(input(), "mới{Enter}");
    await waitFor(() =>
      expect(chips().getByText("Chữ tự do: mới")).toBeVisible(),
    );
    expect(searches).toHaveLength(1);
    const previous = screen.getByText(/Kết quả của điều kiện trước/);
    expect(previous).toBeVisible();
    expect(
      screen
        .getByRole("link", { name: "Hồ sơ tổng hợp minh họa" })
        .closest("ul"),
    ).toHaveAttribute("aria-describedby", previous.id);
    await user.keyboard("{Enter}");
    await waitFor(() => expect(searches).toHaveLength(2));
    expect(searches[1]).toMatchObject({
      position: { titles: { ids: [11] }, freeText: ["mới"] },
    });
    expect(screen.queryByText(/Kết quả của điều kiện trước/)).toBeNull();
    expect(
      chips().getByRole("button", { name: "Tương đương" }),
    ).toHaveAccessibleDescription(/mọi chip chức danh/);
  });

  it("deduplicates parsed and mouse-picked chips by type and catalog identity or text", async () => {
    const exact = searchV2Parsed.chips.filter(
      (chip) => !["AMBIGUOUS", "SUGGEST"].includes(chip.type),
    );
    server.use(
      http.post("/api/candidates/search/v2/parse", () =>
        HttpResponse.json({ chips: [...exact, ...exact], truncated: false }),
      ),
    );
    const { user } = renderPage();
    await ready();
    await user.type(input(), "parse{Enter}");
    await waitFor(() =>
      expect(chips().getAllByRole("listitem")).toHaveLength(5),
    );
    await user.type(input(), "again{Enter}");
    await waitFor(() => expect(input()).toHaveValue(""));
    expect(chips().getAllByRole("listitem")).toHaveLength(5);
    await user.type(input(), "minh");
    await user.click((await screen.findAllByRole("option"))[0]);
    expect(chips().getAllByRole("listitem")).toHaveLength(5);
  });

  it("warns without adding or sending FREE_TEXT longer than 100 Unicode characters", async () => {
    const searches = recordSearch();
    server.use(
      http.post("/api/candidates/search/v2/parse", () =>
        HttpResponse.json({
          chips: [{ type: "FREE_TEXT", text: "á".repeat(101) }],
          truncated: false,
        }),
      ),
    );
    const { user } = renderPage();
    await ready();
    await user.type(input(), "long{Enter}");
    expect(await screen.findByRole("status")).toHaveTextContent(
      "Chữ tự do vượt quá 100 ký tự nên chưa được thêm",
    );
    expect(chips().queryAllByRole("listitem")).toHaveLength(0);
    await user.click(screen.getByRole("button", { name: "Tìm kiếm" }));
    expect(searches).toHaveLength(0);
  });

  it.each(["parse", "search"] as const)(
    "shows ErrorNotice for a %s 400 without exposing raw messages",
    async (endpoint) => {
      const path =
        endpoint === "parse"
          ? "/api/candidates/search/v2/parse"
          : "/api/candidates/search/v2";
      server.use(
        http.post(path, () =>
          HttpResponse.json(
            {
              code: "VALIDATION_ERROR",
              message: "synthetic raw error",
              correlationId: null,
              details: [],
            },
            { status: 400 },
          ),
        ),
      );
      const { user } = renderPage();
      await ready();
      if (endpoint === "parse") await user.type(input(), "failure{Enter}");
      else {
        await user.type(input(), "minh");
        await user.click((await screen.findAllByRole("option"))[0]);
        await user.click(screen.getByRole("button", { name: "Tìm kiếm" }));
      }
      expect(await screen.findByRole("alert")).toHaveTextContent(
        "Dữ liệu gửi chưa hợp lệ.",
      );
      expect(screen.queryByText("synthetic raw error")).toBeNull();
    },
  );

  it("restores person mode, personal text and simple results when going Back after toggling off", async () => {
    const { user, router } = renderPage();
    await ready();
    await user.click(
      screen.getByRole("checkbox", { name: "Tìm theo thông tin cá nhân" }),
    );
    const personInput = screen.getByRole("textbox", {
      name: "Tên / SĐT / email",
    });
    for (const attribute of [
      "role",
      "aria-autocomplete",
      "aria-expanded",
      "aria-controls",
      "aria-activedescendant",
    ])
      expect(personInput).not.toHaveAttribute(attribute);
    await user.type(personInput, "synthetic name{Enter}");
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    await user.click(
      screen.getByRole("checkbox", { name: "Tìm theo thông tin cá nhân" }),
    );
    expect(input()).toBeVisible();
    expect(
      screen.queryByRole("link", { name: "Hồ sơ tổng hợp minh họa" }),
    ).toBeNull();
    await act(() => router.navigate(-1));
    expect(
      screen.getByRole("checkbox", { name: "Tìm theo thông tin cá nhân" }),
    ).toBeChecked();
    expect(
      screen.getByRole("textbox", { name: "Tên / SĐT / email" }),
    ).toHaveValue("synthetic name");
    await screen.findByRole("link", { name: "Hồ sơ tổng hợp minh họa" });
    expect(router.state.location.pathname + router.state.location.search).toBe(
      "/search",
    );
  });

  it("rejects malformed responses and unsafe IDs at every v2 boundary", () => {
    expect(v2OptionsSchema.parse(searchV2Options)).toEqual(searchV2Options);
    expect(v2SuggestSchema.parse(searchV2Suggestions)[0].id).toBe("11");
    expect(v2ParseSchema.parse(searchV2Parsed).chips).toHaveLength(7);
    expect(
      v2SearchSchema.parse(searchV2Page).content[0].bestExperience?.companyId,
    ).toBe("22");
    for (const [schema, data] of [
      [v2OptionsSchema, {}],
      [
        v2SuggestSchema,
        [{ ...searchV2Suggestions[0], id: Number.MAX_SAFE_INTEGER + 1 }],
      ],
      [
        v2ParseSchema,
        {
          chips: [{ type: "TITLE", kind: "TITLE", label: "missing id" }],
          truncated: false,
        },
      ],
      [
        v2SearchSchema,
        {
          ...searchV2Page,
          content: [{ ...searchV2Page.content[0], matches: [{}] }],
        },
      ],
      [
        v2PersonSchema,
        {
          mode: "EMAIL",
          content: [
            {
              id: Number.MAX_SAFE_INTEGER + 1,
              fullName: null,
              bestTitle: null,
              bestCompany: null,
            },
          ],
        },
      ],
    ] as const)
      expect(schema.safeParse(data).success).toBe(false);
  });
});
