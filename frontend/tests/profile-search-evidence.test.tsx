import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { CandidatePage } from "../src/features/candidates/profile-page";

vi.mock("../src/features/candidates/pdf-pane", () => ({
  PdfPane: ({
    documentId,
    page,
    quote,
  }: {
    documentId: string;
    page: number;
    quote: string;
  }) => (
    <output aria-label="PDF selection">
      {documentId}:{page}:{quote}
    </output>
  ),
}));
afterEach(() => vi.unstubAllGlobals());
const span = (page: number, text: string) => ({
  extractionId: 1,
  page,
  start: 0,
  end: 10,
  text,
});
const experienceId = "11111111-1111-4111-8111-111111111111";
it.each([
  ["TITLE", "2", "2:3:title quote"],
  ["COMPANY", "2", "2:4:company quote"],
  ["PRODUCT_NAME", "2", "2:5:general quote"],
  ["TITLE", "999", "1:1:"],
])(
  "opens %s evidence in requested document %s and focuses once",
  async (field, documentId, expected) => {
    let version = 1;
    const profile = () => ({
      id: 1,
      version: version++,
      basic: {},
      basicState: "UNVERIFIED",
      basicOrigin: "MAPPING",
      extensions: {},
      documents: [1, 2].map((id) => ({
        id,
        filename: "synthetic.pdf",
        importedAt: "2026-01-01T00:00:00Z",
      })),
      experiences: [
        {
          id: experienceId,
          documentId: 2,
          resultId: null,
          state: "UNVERIFIED",
          origin: "MAPPING",
          data: {
            title: {
              raw: "Synthetic title",
              evidence: [span(3, "title quote")],
            },
            company: {
              raw: "Synthetic company",
              evidence: [span(4, "company quote")],
            },
            period: { ongoingAsStated: false, state: "PROPOSED" },
            evidence: [span(5, "general quote")],
          },
        },
      ],
    });
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: RequestInfo | URL) =>
        Response.json(String(input).endsWith("/candidates/1") ? profile() : []),
      ),
    );
    const client = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
    const router = createMemoryRouter(
      [{ path: "/candidates/:id", element: <CandidatePage /> }],
      {
        initialEntries: [
          {
            pathname: "/candidates/1",
            state: {
              searchEvidence: {
                experienceId,
                documentId,
                field,
                productId: null,
              },
            },
          },
        ],
      },
    );
    render(
      <QueryClientProvider client={client}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    );
    expect(await screen.findByLabelText("PDF selection")).toHaveTextContent(
      expected,
    );
    expect(
      window.document.getElementById("experience-" + experienceId),
    ).toHaveFocus();
    const user = userEvent.setup();
    await user.click(
      screen.getByRole("button", { name: "Sửa thông tin cơ bản" }),
    );
    const focused = window.document.activeElement;
    await act(() => client.invalidateQueries({ queryKey: ["candidate", "1"] }));
    expect(window.document.activeElement).toBe(focused);
    client.clear();
  },
);
