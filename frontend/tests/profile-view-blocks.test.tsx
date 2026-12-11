import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { CandidatePage } from "../src/features/candidates/profile-page";
import { profileSchema } from "../src/features/candidates/schema";
import initialProfile from "./fixtures/llm-remote/initial-profile.json";

vi.mock("../src/features/candidates/pdf-pane", () => ({
  PdfPane: ({ documentId, page }: { documentId: string; page: number }) => (
    <output aria-label="PDF selection">
      {documentId}:{page}
    </output>
  ),
}));
afterEach(() => vi.unstubAllGlobals());

const item = (
  id: number,
  values: Record<string, unknown>,
  evidence = null,
) => ({
  id,
  state: "UNVERIFIED",
  origin: "MAPPING",
  documentId: 1,
  resultId: null,
  evidence,
  ...values,
});
const profile = (extra: Record<string, unknown> = {}) => ({
  id: 1,
  version: 1,
  basic: { fullName: "Synthetic Tester", hometown: "Synthetic Town" },
  basicState: "UNVERIFIED",
  basicOrigin: "MAPPING",
  extensions: {},
  documents: [
    { id: 1, filename: "synthetic.pdf", importedAt: "2026-01-01T00:00:00Z" },
  ],
  experiences: [],
  ...extra,
});
const full = profile({
  extended: {
    products: [],
    skills: [item(1, { nameRaw: "Synthetic Skill" })],
    educations: [item(2, { schoolRaw: "Synthetic School" })],
    languages: [],
    certificates: [],
  },
  template: {
    references: [item(3, { nameRaw: "Synthetic Referee" })],
    referencesOnRequest: true,
    achievements: [item(4, { kind: "AWARD", nameRaw: "Synthetic Award" })],
    salaries: {
      current: item(5, { kind: "CURRENT", raw: "30 triệu", normalized: false }),
      expected: item(6, {
        kind: "EXPECTED",
        raw: "40-50 triệu",
        minAmount: 40000000,
        maxAmount: 50000000,
        currency: "VND",
        period: "MONTH",
        negotiable: false,
        normalized: true,
      }),
    },
    links: [
      item(7, {
        urlRaw: "synthetic.invalid/a",
        urlNormalized: "https://synthetic.invalid/a",
        kind: "GITHUB",
      }),
      item(8, {
        urlRaw: "javascript:alert(1)",
        urlNormalized: "javascript:alert(1)",
        kind: "OTHER",
      }),
      item(
        9,
        {
          urlRaw: "annotated.invalid",
          urlNormalized: "https://annotated.invalid",
          kind: "OTHER",
        },
        {
          url: { extractionId: 1, page: 4, source: "ANNOTATION", text: "anno" },
        } as never,
      ),
    ],
  },
});

function show(data: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL) =>
      Response.json(String(input).endsWith("/candidates/1") ? data : []),
    ),
  );
  const router = createMemoryRouter(
    [{ path: "/candidates/:id", element: <CandidatePage /> }],
    { initialEntries: ["/candidates/1"] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

it("renders the seven blocks in order", async () => {
  show(full);
  await screen.findByRole("heading", { name: "Skills" });
  const titles = screen
    .getAllByRole("heading", { level: 2 })
    .map((h) => h.textContent);
  const wanted = [
    "Thông tin cơ bản",
    "Skills",
    "Kinh nghiệm",
    "Giáo dục",
    "Achievements & Training",
    "References",
    "Lương",
  ];
  expect(titles.filter((t) => wanted.includes(t ?? ""))).toEqual(wanted);
});

it("links only http(s), with rel and annotation evidence opening its page", async () => {
  const user = userEvent.setup();
  show(full);
  const good = await screen.findByRole("link", { name: "synthetic.invalid/a" });
  expect(good).toHaveAttribute("href", "https://synthetic.invalid/a");
  expect(good).toHaveAttribute("target", "_blank");
  expect(good).toHaveAttribute("rel", "noopener noreferrer");
  expect(screen.queryByRole("link", { name: /javascript/ })).toBeNull();
  expect(screen.getByText("javascript:alert(1)")).toBeInTheDocument();
  await user.click(
    screen.getByRole("button", { name: "Đối chiếu liên kết trang 4" }),
  );
  expect(await screen.findByLabelText("PDF selection")).toHaveTextContent(
    "1:4",
  );
});

it("warns on unnormalized salary and flags references on request", async () => {
  show(full);
  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("Chưa chuẩn hóa được mức lương");
  const salary = screen.getByRole("region", { name: "Lương" });
  expect(within(salary).getByText(/40\.000\.000 – 50\.000\.000/)).toBeVisible();
  expect(screen.getByText("Cung cấp khi được yêu cầu")).toBeVisible();
});

it("does not break when extended and template are missing", async () => {
  show(profile());
  await screen.findByRole("heading", { name: "Lương" });
  expect(screen.getAllByText("Chưa có").length).toBeGreaterThan(3);
  expect(screen.queryByText("Cung cấp khi được yêu cầu")).toBeNull();
});

it("parses the backend fixture with empty template", () => {
  const parsed = profileSchema.parse(initialProfile);
  expect(parsed.template.referencesOnRequest).toBe(false);
  expect(parsed.extended.skills).toEqual([]);
});
