import { http, HttpResponse } from "msw";

export const searchV2Options = {
  provinces: [{ code: "ha noi", name: "Hà Nội", status: "CURRENT" as const }],
  provinceAliases: [{ alias: "Hà Nội", code: "ha noi" }],
  languages: [{ code: "en", label: "en" }],
  domains: [{ code: "FMCG", label: "Hàng tiêu dùng" }],
};
/** Dev/browser options only: more provinces so both popover groups show. */
const searchV2DevOptions = {
  ...searchV2Options,
  provinces: [
    { code: "ha noi", name: "Hà Nội", status: "CURRENT" as const },
    { code: "da nang", name: "Đà Nẵng", status: "CURRENT" as const },
    { code: "lam dong", name: "Lâm Đồng", status: "CURRENT" as const },
    {
      code: "binh thuan",
      name: "Bình Thuận",
      status: "FORMER" as const,
      currentName: "Lâm Đồng",
    },
    {
      code: "dak nong",
      name: "Đắk Nông",
      status: "FORMER" as const,
      currentName: "Lâm Đồng",
    },
  ],
};
export const searchV2Suggestions = [
  {
    kind: "TITLE",
    id: 11,
    code: null,
    label: "Quản lý minh họa",
    parentName: null,
    candidateCount: 3,
  },
  {
    kind: "COMPANY",
    id: 22,
    code: null,
    label: "Công ty minh họa",
    parentName: "Tập đoàn tổng hợp",
    candidateCount: 5,
  },
  {
    kind: "PRODUCT",
    id: null,
    code: null,
    label: "Sản phẩm tổng hợp",
    parentName: null,
    candidateCount: 2,
  },
  {
    kind: "DOMAIN",
    id: null,
    code: "FMCG",
    label: "Hàng tiêu dùng",
    parentName: null,
    candidateCount: 4,
  },
];
export const searchV2Parsed = {
  chips: [
    { type: "TITLE", kind: "TITLE", id: 11, label: "Quản lý minh họa" },
    { type: "COMPANY", kind: "COMPANY", id: 22, label: "Công ty minh họa" },
    { type: "PRODUCT", kind: "PRODUCT", label: "Sản phẩm tổng hợp" },
    { type: "DOMAIN", kind: "DOMAIN", code: "FMCG", label: "Hàng tiêu dùng" },
    {
      type: "AMBIGUOUS",
      text: "Tổng hợp",
      options: [
        { kind: "TITLE", id: 12, label: "Chức danh tổng hợp" },
        { kind: "COMPANY", id: 23, label: "Công ty tổng hợp" },
      ],
    },
    {
      type: "SUGGEST",
      text: "gần đúng",
      candidates: [{ kind: "PRODUCT", label: "Sản phẩm gần đúng" }],
    },
    { type: "FREE_TEXT", text: "chữ tự do" },
  ],
  truncated: false,
};
export const searchV2Page = {
  content: [
    {
      id: 123,
      fullName: "Hồ sơ tổng hợp minh họa",
      group: "EXACT",
      score: 0.75,
      bestExperience: {
        id: "00000000-0000-4000-8000-000000000001",
        companyId: 22,
        companyRaw: null,
        companyName: "Công ty minh họa",
        parentCompanyName: null,
        titleId: 11,
        titleRaw: null,
        titleName: "Quản lý minh họa",
        startDate: "2020-01-01",
        endDate: null,
      },
      matches: [],
      unknown: [],
      province: null,
      aiSuggested: false,
      viaReference: false,
    },
  ],
  nextCursor: "synthetic-cursor",
  hasNext: true,
};
export const searchV2ApiHandlers = [
  http.get("/api/candidates/search/v2/options", () =>
    HttpResponse.json(searchV2DevOptions),
  ),
  http.post("/api/candidates/search/v2/suggest", () =>
    HttpResponse.json(searchV2Suggestions),
  ),
  http.post("/api/candidates/search/v2/parse", () =>
    HttpResponse.json(searchV2Parsed),
  ),
  http.post("/api/candidates/search/v2", async ({ request }) => {
    const body = (await request.json()) as { cursor?: string };
    return HttpResponse.json(
      body.cursor
        ? {
            ...searchV2Page,
            content: [
              {
                ...searchV2Page.content[0],
                id: 124,
                fullName: "Hồ sơ tổng hợp tiếp theo",
              },
            ],
            nextCursor: null,
            hasNext: false,
          }
        : {
            ...searchV2Page,
            content: [
              ...searchV2Page.content,
              {
                id: 125,
                fullName: "Hồ sơ khớp một phần minh họa",
                group: "PARTIAL",
                matchedKinds: ["TITLE"],
                missingKinds: ["COMPANY"],
                score: 0.4,
                bestExperience: null,
                matches: [],
                unknown: [],
                province: null,
                aiSuggested: false,
                viaReference: false,
              },
            ],
          },
    );
  }),
  http.post("/api/candidates/search/v2/person", () =>
    HttpResponse.json({
      mode: "NAME",
      content: [
        {
          id: 123,
          fullName: "Hồ sơ tổng hợp minh họa",
          bestTitle: null,
          bestCompany: null,
        },
      ],
    }),
  ),
];
export const searchV2Handlers = [
  http.get("/api/auth/csrf", () =>
    HttpResponse.json({ token: "synthetic", headerName: "X-CSRF-TOKEN" }),
  ),
  ...searchV2ApiHandlers,
];
