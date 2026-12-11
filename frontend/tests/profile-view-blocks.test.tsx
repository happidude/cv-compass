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
    achievements: [item(4, { kind: "TRAINING", nameRaw: "Synthetic Award" })],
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
        kind: "FACEBOOK",
      }),
      item(
        9,
        {
          urlRaw: "annotated.invalid",
          urlNormalized: "https://annotated.invalid",
          kind: "PORTFOLIO",
        },
        {
          url: { extractionId: 1, page: 4, source: "ANNOTATION", text: null },
          broken: { page: "x" },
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
  for (const name of [
    "Skills",
    "Giáo dục",
    "Achievements & Training",
    "References",
    "Lương",
  ]) {
    expect(
      within(screen.getByRole("region", { name })).getAllByText("Chưa có")
        .length,
    ).toBeGreaterThan(0);
  }
  expect(screen.queryByText("Cung cấp khi được yêu cầu")).toBeNull();
});

it("shows labels for enums and a text span chip opening its page", async () => {
  const user = userEvent.setup();
  show(
    profile({
      extended: {
        products: [],
        skills: [
          item(1, { nameRaw: "Synthetic Skill" }, {
            name: {
              extractionId: 1,
              page: 3,
              start: 4,
              end: 9,
              text: "Skill",
            },
          } as never),
        ],
        educations: [],
        languages: [],
        certificates: [],
      },
      template: {
        references: [],
        referencesOnRequest: false,
        achievements: [
          item(2, { kind: "TRAINING", nameRaw: "Synthetic Course" }),
        ],
        salaries: {
          current: item(3, {
            kind: "CURRENT",
            raw: "100 USD/giờ net",
            minAmount: 100,
            maxAmount: 100,
            currency: "USD",
            period: "HOUR",
            taxBasis: "NET",
            negotiable: false,
            normalized: true,
          }),
          expected: item(4, {
            kind: "EXPECTED",
            raw: "Thương lượng",
            negotiable: true,
            normalized: true,
          }),
        },
        links: [],
      },
    }),
  );
  expect(await screen.findByText("Đào tạo")).toBeVisible();
  const salary = screen.getByRole("region", { name: "Lương" });
  expect(within(salary).getByText(/100 USD \/ giờ, Net/)).toBeVisible();
  expect(within(salary).queryByText(/100 – 100/)).toBeNull();
  expect(within(salary).getByText(/Chuẩn hóa: Thương lượng$/)).toBeVisible();
  expect(screen.getAllByText(/Nguồn Mapping/).length).toBeGreaterThan(0);
  await user.click(
    screen.getByRole("button", { name: "Đối chiếu trang 3, đoạn 1" }),
  );
  expect(await screen.findByLabelText("PDF selection")).toHaveTextContent(
    "1:3",
  );
});

it("shows products only under their own experience and falls back for OTHER", async () => {
  const exp = (id: string) => ({
    id,
    documentId: 1,
    resultId: null,
    state: "UNVERIFIED",
    origin: "MAPPING",
    data: {
      title: { raw: "T" + id.slice(0, 1) },
      company: { raw: "C" + id.slice(0, 1) },
      period: { ongoingAsStated: false, state: "PROPOSED" },
    },
  });
  const a = "11111111-1111-4111-8111-111111111111";
  const b = "22222222-2222-4222-8222-222222222222";
  show(
    profile({
      experiences: [exp(a), exp(b)],
      extended: {
        products: [
          item(1, {
            experienceId: a,
            nameRaw: "Synthetic Product",
            domainCode: "OTHER",
            domainOtherLabel: null,
            domainLabel: "Khác",
          }),
        ],
        skills: [],
        educations: [],
        languages: [],
        certificates: [],
      },
    }),
  );
  const cards = await screen.findAllByRole("article");
  expect(within(cards[0]).getByText("Synthetic Product")).toBeVisible();
  expect(within(cards[0]).getByText(/Khác/)).toBeVisible();
  expect(within(cards[1]).queryByText("Synthetic Product")).toBeNull();
});

it("parses a non-empty extended and template payload", () => {
  const parsed = profileSchema.parse(full);
  expect(parsed.extended.skills).toHaveLength(1);
  expect(parsed.template.links).toHaveLength(3);
  expect(parsed.template.links[2].evidence?.broken).toBeNull();
  expect(parsed.template.salaries.current?.id).toBe("5");
});

it("parses the backend fixture with empty template", () => {
  const parsed = profileSchema.parse(initialProfile);
  expect(parsed.template.referencesOnRequest).toBe(false);
  expect(parsed.extended.skills).toEqual([]);
});
