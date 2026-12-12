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
type Posted = { url: string; version: number };
function setup(
  data: unknown,
  {
    hold,
    history = [],
    posted,
    fail,
    conflict,
  }: {
    hold?: Promise<void>;
    history?: unknown[];
    posted?: Posted[];
    fail?: boolean;
    conflict?: boolean;
  } = {},
) {
  let version = (data as { version: number }).version;
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith("/auth/csrf"))
        return Response.json({ token: "t", headerName: "X-CSRF-TOKEN" });
      if (init?.method && init.method !== "GET") {
        if (hold) await hold;
        const body = JSON.parse(String(init.body)) as { version: number };
        posted?.push({ url, version: body.version });
        if (conflict)
          return Response.json(
            {
              code: "VERSION_CONFLICT",
              message: "synthetic",
              correlationId: null,
              details: [],
            },
            { status: 409 },
          );
        if (fail)
          return Response.json({ code: "BAD_REQUEST" }, { status: 400 });
        version += 1;
        return Response.json({ ...(data as object), version });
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

it("queues writes so the second request carries the version of the first result", async () => {
  const posted: Posted[] = [];
  setup(profile([item(11), item(12)]), { posted });
  const user = userEvent.setup();
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const [first, second] = skills.getAllByRole("button", {
    name: "Xác nhận kỹ năng",
  });
  await user.click(first!);
  await user.click(second!);
  await waitFor(() => expect(posted).toHaveLength(2));
  expect(posted.map((w) => w.version)).toEqual([7, 8]);
});

it("re-enables the button when its request fails", async () => {
  const posted: Posted[] = [];
  setup(profile([item(11)]), { posted, fail: true });
  const user = userEvent.setup();
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const confirm = skills.getByRole("button", { name: "Xác nhận kỹ năng" });
  await user.click(confirm);
  await waitFor(() => expect(posted).toHaveLength(1));
  await waitFor(() => expect(confirm).toBeEnabled());
});

it("shows only the auto-approved badge and no confirm for an auto-approved item", async () => {
  setup(profile([item(11, { autoApproved: true })]));
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  expect(skills.getByText("Tự động duyệt")).toBeInTheDocument();
  expect(skills.queryByText(/Chưa xác nhận/)).toBeNull();
  expect(skills.queryByRole("button", { name: "Xác nhận kỹ năng" })).toBeNull();
});

it("closes the item menu with Escape and returns focus to its button", async () => {
  setup(profile([item(11)]));
  const user = userEvent.setup();
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const trigger = skills.getByRole("button", { name: "Thao tác kỹ năng" });
  expect(trigger).toHaveAttribute("aria-expanded", "false");
  await user.click(trigger);
  expect(trigger).toHaveAttribute("aria-expanded", "true");
  expect(skills.getByRole("menuitem", { name: "Sửa kỹ năng" })).toHaveFocus();
  await user.keyboard("{Escape}");
  expect(skills.queryByRole("menu")).toBeNull();
  expect(trigger).toHaveFocus();
});

it("renders each short item as one row with its own name and actions", async () => {
  setup(profile([item(11), item(12)]));
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const rows = skills.getAllByRole("listitem");
  expect(rows).toHaveLength(2);
  [11, 12].forEach((id, index) => {
    const row = within(rows[index]!);
    expect(row.getByText(`Synthetic Skill ${id}`)).toBeVisible();
    expect(row.getByRole("button", { name: "Xác nhận kỹ năng" })).toBeVisible();
    expect(row.getByRole("button", { name: "Thao tác kỹ năng" })).toBeVisible();
  });
});

it("keeps form B open when the write of item A finishes", async () => {
  setup(profile([item(11), item(12)]));
  const user = userEvent.setup();
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const rows = skills.getAllByRole("listitem");
  await user.click(
    within(rows[1]!).getByRole("button", { name: "Thao tác kỹ năng" }),
  );
  await user.click(screen.getByRole("menuitem", { name: "Sửa kỹ năng" }));
  expect(within(rows[1]!).getByText("Sửa kỹ năng")).toBeVisible();
  const first = within(rows[0]!).getByRole("button", {
    name: "Xác nhận kỹ năng",
  });
  const posts = () =>
    vi.mocked(fetch).mock.calls.filter(([, init]) => init?.method === "POST")
      .length;
  await user.click(first);
  await waitFor(() => expect(posts()).toBe(1));
  await waitFor(() => expect(first).toBeEnabled());
  expect(within(rows[1]!).getByText("Sửa kỹ năng")).toBeVisible();
});

it("drops queued writes after a version conflict and keeps its message", async () => {
  const posted: Posted[] = [];
  let release = () => {};
  const hold = new Promise<void>((resolve) => (release = resolve));
  setup(profile([item(11), item(12)]), { posted, conflict: true, hold });
  const user = userEvent.setup();
  const skills = within(await screen.findByRole("region", { name: "Skills" }));
  const [first, second] = skills.getAllByRole("button", {
    name: "Xác nhận kỹ năng",
  });
  await user.click(first!);
  await user.click(second!);
  release();
  const alert = await screen.findByRole("alert");
  expect(alert).toHaveTextContent("Xung đột phiên bản");
  await waitFor(() => expect(second).toBeEnabled());
  expect(posted).toHaveLength(1);
  expect(screen.getByRole("alert")).toHaveTextContent("Xung đột phiên bản");
});
