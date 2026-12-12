import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { CandidatePage } from "../src/features/candidates/profile-page";

vi.mock("../src/features/candidates/pdf-pane", () => ({
  PdfPane: () => <output aria-label="PDF selection" />,
}));
afterEach(() => vi.unstubAllGlobals());

const item = (id: number, values: Record<string, unknown> = {}) => ({
  id,
  state: "UNVERIFIED",
  origin: "MAPPING",
  documentId: 1,
  resultId: null,
  evidence: null,
  nameRaw: `Synthetic Skill ${id}`,
  ...values,
});
const profile = (skills: unknown[], extra: Record<string, unknown> = {}) => ({
  id: 1,
  version: 7,
  basic: { fullName: "Synthetic Tester" },
  basicState: "UNVERIFIED",
  basicOrigin: "MAPPING",
  extensions: {},
  documents: [
    { id: 1, filename: "synthetic.pdf", importedAt: "2026-01-01T00:00:00Z" },
  ],
  experiences: [],
  extended: {
    products: [],
    skills,
    educations: [],
    languages: [],
    certificates: [],
  },
  template: {
    references: [],
    referencesOnRequest: false,
    achievements: [],
    salaries: { current: null, expected: null },
    links: [],
  },
  ...extra,
});
const longText = "Synthetic mô tả dài ".repeat(15);
function setup(
  data: unknown,
  { hold, history = [] }: { hold?: Promise<void>; history?: unknown[] } = {},
) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith("/auth/csrf"))
        return Response.json({ token: "t", headerName: "X-CSRF-TOKEN" });
      if (init?.method && init.method !== "GET") {
        if (hold) await hold;
        return Response.json(data);
      }
      if (url.endsWith("/proposals")) return Response.json([]);
      if (url.endsWith("/history")) return Response.json(history);
      return Response.json(data);
    }),
  );
  const router = createMemoryRouter(
    [{ path: "/candidates/:id", element: <CandidatePage /> }],
    { initialEntries: ["/candidates/1"] },
  );
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

it("locks only the pressed item while its request is pending", async () => {
  let release = () => {};
  const hold = new Promise<void>((resolve) => (release = resolve));
  setup(profile([item(11), item(12)]), { hold });
  const user = userEvent.setup();
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const [first, second] = skills.getAllByRole("button", {
    name: "Xác nhận kỹ năng",
  });
  await user.click(first!);
  await waitFor(() => expect(first).toBeDisabled());
  expect(second).toBeEnabled();
  expect(
    screen.getByRole("button", { name: "Xác nhận thông tin cơ bản" }),
  ).toBeEnabled();
  release();
  await waitFor(() => expect(first).toBeEnabled());
});

it("shows auto-approved badge without confirm only for autoApproved items", async () => {
  setup(
    profile(
      [
        item(11, { autoApproved: true, documentSource: "IMPORT" }),
        item(12, { documentSource: "UPLOAD", autoApproved: false }),
      ],
      { basicAutoApproved: true, basicSource: "IMPORT" },
    ),
  );
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  expect(skills.getAllByText("Tự động duyệt")).toHaveLength(1);
  expect(
    skills.getAllByRole("button", { name: "Xác nhận kỹ năng" }),
  ).toHaveLength(1);
  expect(screen.getAllByText("Tự động duyệt")).toHaveLength(2);
  expect(
    screen.queryByRole("button", { name: "Xác nhận thông tin cơ bản" }),
  ).toBeNull();
});

it("renders history as a field table with expandable long values", async () => {
  setup(profile([]), {
    history: [
      {
        id: 3,
        version: 7,
        actor: "synthetic-user",
        action: "EDIT",
        actionLabel: "Sửa kỹ năng",
        changes: [
          {
            section: "skills",
            field: "name",
            label: "Tên kỹ năng",
            before: "A",
            after: longText,
          },
        ],
        before: { raw: "RAW_JSON_MARK" },
        after: {},
        at: "2026-12-11T03:00:00Z",
      },
    ],
  });
  const history = within(
    await screen.findByRole("region", { name: "Lịch sử thay đổi" }),
  );
  expect(await history.findByText("Sửa kỹ năng")).toBeVisible();
  expect(history.getByRole("columnheader", { name: "Trước" })).toBeVisible();
  expect(history.queryByText(/RAW_JSON_MARK/)).toBeNull();
  await userEvent.click(history.getByRole("button", { name: "Xem thêm" }));
  expect(history.getByRole("button", { name: "Thu gọn" })).toBeVisible();
});
