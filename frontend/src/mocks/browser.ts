import { http, HttpResponse } from "msw";
import { setupWorker } from "msw/browser";
import { handlers } from "./handlers";
import { searchV2ApiHandlers, searchV2Page } from "./search-v2";
// Browser tests of the legacy search page set this flag (via addInitScript);
// page.route cannot intercept requests that the mock service worker answers.
export const legacySearchFlag = "cv-compass.mock.legacy-search";
// Synthetic row for the running mock app only (unit tests share searchV2Page):
// shows province source, reference badge and a highlighted summary.
const browserRow = {
  ...searchV2Page.content[0],
  id: 125,
  fullName: "Synthetic Ứng viên minh họa",
  group: "EXACT" as const,
  province: { code: "ha noi", name: "Hà Nội", source: "HOMETOWN" as const },
  viaReference: true,
  matches: [
    {
      criterion: "PRODUCT" as const,
      kind: "REFERENCE" as const,
      score: 1,
      value: "Synthetic Người tham chiếu",
      evidence: {
        experienceId: null,
        productId: null,
        field: "REFERENCE_TITLE" as const,
        documentId: null,
      },
    },
    {
      criterion: "PRODUCT" as const,
      kind: "SUMMARY" as const,
      score: 1,
      value: "Synthetic: phụ trách sản phẩm tổng hợp cho khối bán lẻ.",
      evidence: {
        experienceId: null,
        productId: null,
        field: "SUMMARY" as const,
        documentId: null,
      },
    },
  ],
};
const browserSearch = http.post(
  "/api/candidates/search/v2",
  async ({ request }) => {
    const body = (await request.json()) as { cursor?: string };
    return HttpResponse.json(
      body.cursor
        ? {
            ...searchV2Page,
            content: [
              { ...browserRow, id: 126, matches: [], viaReference: false },
            ],
            nextCursor: null,
            hasNext: false,
          }
        : { ...searchV2Page, content: [...searchV2Page.content, browserRow] },
    );
  },
);
// v2 handlers go first so the v2 options endpoint wins over the legacy 404 stub.
const v2 = localStorage.getItem(legacySearchFlag)
  ? []
  : [browserSearch, ...searchV2ApiHandlers];
export const worker = setupWorker(...v2, ...handlers);
