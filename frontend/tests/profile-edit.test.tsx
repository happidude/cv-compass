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

const item = (
  id: number,
  values: Record<string, unknown>,
  state = "UNVERIFIED",
) => ({
  id,
  state,
  origin: "MAPPING",
  documentId: 1,
  resultId: null,
  evidence: null,
  ...values,
});
const base = {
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
    skills: [item(11, { nameRaw: "Synthetic Skill" })],
    educations: [],
    languages: [],
    certificates: [],
  },
  template: {
    references: [],
    referencesOnRequest: false,
    achievements: [],
    salaries: {
      current: item(21, {
        kind: "CURRENT",
        raw: "30 triệu",
        minAmount: 30000000,
        currency: "VND",
        normalized: true,
        negotiable: false,
      }),
      expected: null,
    },
    links: [],
  },
};
const proposalBase = {
  id: "b0000000-0000-4000-8000-000000000001",
  documentId: 1,
  resultId: 5,
};

type Write = { url: string; body: Record<string, unknown> };
function setup({
  proposals = [] as unknown[],
  fail,
}: { proposals?: unknown[]; fail?: { status: number; code: string } } = {}) {
  const writes: Write[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith("/auth/csrf"))
        return Response.json({
          token: "synthetic",
          headerName: "X-CSRF-TOKEN",
        });
      if (init?.method && init.method !== "GET") {
        writes.push({ url, body: JSON.parse(String(init.body)) });
        if (fail)
          return Response.json(
            {
              code: fail.code,
              message: "safe",
              correlationId: null,
              details: [],
            },
            { status: fail.status },
          );
        return Response.json(base);
      }
      if (url.endsWith("/proposals")) return Response.json(proposals);
      if (url.endsWith("/history")) return Response.json([]);
      return Response.json(base);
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
  return writes;
}
const region = (name: string) => screen.findByRole("region", { name });

it("sends CONFIRM, SAVE and DELETE for a skill with itemId and version", async () => {
  const writes = setup();
  const user = userEvent.setup();
  vi.spyOn(window, "confirm").mockReturnValue(true);
  const skills = within(await region("Skills"));
  await user.click(skills.getByRole("button", { name: "Xác nhận kỹ năng" }));
  await user.click(skills.getByRole("button", { name: "Sửa kỹ năng" }));
  const name = skills.getByLabelText("Tên kỹ năng");
  await user.clear(name);
  await user.type(name, "Edited Skill");
  await user.click(skills.getByRole("button", { name: "Lưu" }));
  await user.click(skills.getByRole("button", { name: "Xóa kỹ năng" }));
  await waitFor(() => expect(writes).toHaveLength(3));
  expect(writes.map((w) => [w.url.split("/api")[1], w.body])).toEqual([
    [
      "/candidates/1/extended/skills",
      { operation: "CONFIRM", itemId: 11, version: 7 },
    ],
    [
      "/candidates/1/extended/skills",
      {
        operation: "SAVE",
        itemId: 11,
        data: { name: "Edited Skill" },
        version: 7,
      },
    ],
    [
      "/candidates/1/extended/skills",
      { operation: "DELETE", itemId: 11, version: 7 },
    ],
  ]);
});

it("adds a reference without itemId and nulls empty optional fields", async () => {
  const writes = setup();
  const user = userEvent.setup();
  const refs = within(await region("References"));
  await user.click(refs.getByRole("button", { name: "Thêm người tham chiếu" }));
  await user.type(refs.getByLabelText("Họ tên"), "Synthetic Referee");
  await user.type(refs.getByLabelText("Email"), "ref@synthetic.invalid");
  await user.click(refs.getByRole("button", { name: "Lưu" }));
  await waitFor(() => expect(writes).toHaveLength(1));
  expect(writes[0].url).toMatch(/\/candidates\/1\/extended\/references$/);
  expect(writes[0].body).toEqual({
    operation: "SAVE",
    data: {
      name: "Synthetic Referee",
      title: null,
      company: null,
      relation: null,
      email: "ref@synthetic.invalid",
      phone: null,
    },
    version: 7,
  });
});

it("sends only the touched salary normalization (negotiable) with raw and kind", async () => {
  const writes = setup();
  const user = userEvent.setup();
  const salary = within(await region("Lương"));
  await user.click(salary.getByRole("button", { name: "Sửa lương" }));
  await user.click(salary.getByLabelText("Thương lượng"));
  await user.click(salary.getByRole("button", { name: "Lưu" }));
  await waitFor(() => expect(writes).toHaveLength(1));
  expect(writes[0].body).toEqual({
    operation: "SAVE",
    itemId: 21,
    data: { kind: "CURRENT", raw: "30 triệu", negotiable: true },
    version: 7,
  });
});

it("shows the link error from a 400 LINK_INVALID and keeps the form open", async () => {
  setup({ fail: { status: 400, code: "LINK_INVALID" } });
  const user = userEvent.setup();
  const basic = within(await region("Thông tin cơ bản"));
  await user.click(basic.getByRole("button", { name: "Thêm liên kết" }));
  await user.type(
    basic.getByLabelText("Địa chỉ liên kết"),
    "ftp://synthetic.invalid",
  );
  await user.click(basic.getByRole("button", { name: "Lưu" }));
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "Chỉ nhận địa chỉ http hoặc https",
  );
  expect(basic.getByLabelText("Địa chỉ liên kết")).toBeInTheDocument();
});

it("tells the user to reload on a version conflict and reports duplicates", async () => {
  setup({ fail: { status: 409, code: "VERSION_CONFLICT" } });
  const user = userEvent.setup();
  const skills = within(await region("Skills"));
  await user.click(skills.getByRole("button", { name: "Xác nhận kỹ năng" }));
  expect(await screen.findByRole("alert")).toHaveTextContent(
    "Xung đột phiên bản",
  );
  expect(
    screen.getByRole("button", { name: "Tải lại phiên bản mới" }),
  ).toBeVisible();
});

it("reports DUPLICATE_VALUE", async () => {
  setup({ fail: { status: 409, code: "DUPLICATE_VALUE" } });
  const user = userEvent.setup();
  const skills = within(await region("Skills"));
  await user.click(skills.getByRole("button", { name: "Thêm kỹ năng" }));
  await user.type(skills.getByLabelText("Tên kỹ năng"), "Synthetic Skill");
  await user.click(skills.getByRole("button", { name: "Lưu" }));
  expect(await screen.findByRole("alert")).toHaveTextContent("trùng");
});

it("renders an EXTENDED proposal and accepts or rejects it", async () => {
  const writes = setup({
    proposals: [
      {
        ...proposalBase,
        kind: "EXTENDED",
        data: {
          section: "education",
          items: [
            {
              school: "Synthetic University",
              degree: "BSc",
              start: { year: 2015, month: 9 },
            },
          ],
        },
      },
    ],
  });
  const user = userEvent.setup();
  const proposal = within(await region("Đề xuất học vấn"));
  expect(
    proposal.getByText(/Synthetic University · BSc · 09\/2015/),
  ).toBeVisible();
  expect(proposal.queryByRole("button", { name: /Sửa/ })).toBeNull();
  await user.click(proposal.getByRole("button", { name: "Chấp nhận đề xuất" }));
  await user.click(proposal.getByRole("button", { name: "Từ chối đề xuất" }));
  await waitFor(() => expect(writes).toHaveLength(2));
  expect(writes.map((w) => w.body.decision)).toEqual(["ACCEPT", "REJECT"]);
  expect(writes[0].url).toMatch(/\/proposals\/b0000000/);
});

it("shows objective, hometown and the flag of a personal proposal and lets EDIT drop the flag", async () => {
  const writes = setup({
    proposals: [
      {
        ...proposalBase,
        kind: "PERSONAL_INFO",
        data: {
          patch: { objective: "Synthetic goal", hometown: "Synthetic Town" },
          metadata: { schemaVersion: 1, fields: {} },
          referencesOnRequest: true,
        },
      },
    ],
  });
  const user = userEvent.setup();
  expect(await screen.findByText("Synthetic goal")).toBeVisible();
  expect(screen.getByText("Synthetic Town")).toBeVisible();
  expect(screen.getByText(/Đề xuất: cung cấp người tham chiếu/)).toBeVisible();
  await user.click(screen.getByRole("button", { name: "Sửa đề xuất rồi lưu" }));
  await user.click(screen.getByLabelText(/Cung cấp người tham chiếu/));
  await user.click(
    screen.getByRole("button", { name: "Lưu thông tin cơ bản" }),
  );
  await waitFor(() => expect(writes).toHaveLength(1));
  expect(writes[0].body).toMatchObject({
    decision: "EDIT",
    data: {
      objective: "Synthetic goal",
      hometown: "Synthetic Town",
      referencesOnRequest: false,
    },
  });
});

it("sends the references flag and objective through the basic edit", async () => {
  const writes = setup();
  const user = userEvent.setup();
  await screen.findByRole("heading", { name: "Skills" });
  await user.click(
    screen.getByRole("button", { name: "Sửa thông tin cơ bản" }),
  );
  await user.type(screen.getByLabelText("Mục tiêu"), "Synthetic goal");
  await user.click(screen.getByLabelText(/Cung cấp người tham chiếu/));
  await user.click(
    screen.getByRole("button", { name: "Lưu thông tin cơ bản" }),
  );
  await waitFor(() => expect(writes).toHaveLength(1));
  expect(writes[0].url).toMatch(/\/candidates\/1\/basic$/);
  expect(writes[0].body).toEqual({
    data: { objective: "Synthetic goal", referencesOnRequest: true },
    confirm: false,
    version: 7,
  });
});
