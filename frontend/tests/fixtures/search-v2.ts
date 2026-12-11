import { searchV2Options, searchV2Page } from "../../src/mocks/search-v2";

export const filterOptions = {
  ...searchV2Options,
  provinces: [
    ...searchV2Options.provinces,
    {
      code: "ho chi minh",
      name: "Thành phố Hồ Chí Minh",
      status: "CURRENT" as const,
    },
    {
      code: "ba ria - vung tau",
      name: "Bà Rịa - Vũng Tàu",
      status: "FORMER" as const,
    },
  ],
  provinceAliases: [
    ...searchV2Options.provinceAliases,
    { code: "ho chi minh", alias: "Bình Dương" },
    { code: "ba ria - vung tau", alias: "BRVT" },
    { code: "ho chi minh", alias: "TPHCM" },
  ],
  languages: [
    { code: "en", label: "en" },
    { code: "fr", label: "fr" },
  ],
};
const evidence = {
  experienceId: "11111111-1111-4111-8111-111111111111",
  documentId: 2,
  productId: null,
  field: "TITLE",
};
export const groupedPage = {
  ...searchV2Page,
  content: [
    {
      ...searchV2Page.content[0],
      id: 1,
      fullName: "Ứng viên tổng hợp A",
      aiSuggested: true,
      viaReference: false,
      bestExperience: {
        ...searchV2Page.content[0].bestExperience,
        parentCompanyName: "Tập đoàn tổng hợp",
      },
      province: {
        code: "ho chi minh",
        name: "Thành phố Hồ Chí Minh",
        source: "LOCATION",
      },
      matches: [
        {
          criterion: "COMPANY",
          kind: "GROUP",
          score: 0.7,
          value: 22,
          evidence,
        },
        {
          criterion: "PRODUCT",
          kind: "FUZZY",
          score: 0.86,
          value: "Sản phẩm tổng hợp",
          evidence,
        },
      ],
    },
    {
      ...searchV2Page.content[0],
      id: 2,
      group: "EQUIVALENT",
      fullName: "Ứng viên tổng hợp B",
      matches: [
        {
          criterion: "TITLE",
          kind: "EQUIVALENT",
          score: 1,
          value: 11,
          evidence,
        },
      ],
    },
    {
      ...searchV2Page.content[0],
      id: 3,
      group: "UNKNOWN",
      fullName: "Ứng viên tổng hợp C",
      bestExperience: null,
      unknown: ["BIRTH_YEAR", "PROVINCE"],
    },
  ],
};
