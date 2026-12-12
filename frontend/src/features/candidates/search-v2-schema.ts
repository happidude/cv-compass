import { z } from "zod";
import { idSchema, countSchema } from "../../shared/schema";

export const searchKindSchema = z.enum([
  "TITLE",
  "COMPANY",
  "PRODUCT",
  "DOMAIN",
]);
const choiceFields = {
  kind: searchKindSchema,
  id: idSchema.nullish(),
  code: z.string().nullish(),
  label: z.string(),
};
export const searchChoiceSchema = z
  .object(choiceFields)
  .refine((choice) =>
    choice.kind === "TITLE" || choice.kind === "COMPANY"
      ? choice.id != null
      : choice.kind !== "DOMAIN" || choice.code != null,
  );
export const v2SuggestSchema = z.array(
  z
    .object({
      ...choiceFields,
      parentName: z.string().nullable(),
      candidateCount: countSchema,
    })
    .refine((choice) =>
      choice.kind === "TITLE" || choice.kind === "COMPANY"
        ? choice.id != null
        : choice.kind !== "DOMAIN" || choice.code != null,
    ),
);
export const v2ChipSchema = z.discriminatedUnion("type", [
  z.object({
    type: z.literal("TITLE"),
    kind: z.literal("TITLE"),
    id: idSchema,
    label: z.string(),
  }),
  z.object({
    type: z.literal("COMPANY"),
    kind: z.literal("COMPANY"),
    id: idSchema,
    label: z.string(),
  }),
  z.object({
    type: z.literal("PRODUCT"),
    kind: z.literal("PRODUCT"),
    label: z.string(),
  }),
  z.object({
    type: z.literal("DOMAIN"),
    kind: z.literal("DOMAIN"),
    code: z.string(),
    label: z.string(),
  }),
  z.object({ type: z.literal("FREE_TEXT"), text: z.string() }),
  z.object({
    type: z.literal("AMBIGUOUS"),
    text: z.string(),
    options: z.array(searchChoiceSchema),
  }),
  z.object({
    type: z.literal("SUGGEST"),
    text: z.string(),
    candidates: z.array(searchChoiceSchema),
  }),
]);
export const v2ParseSchema = z.object({
  chips: z.array(v2ChipSchema),
  truncated: z.boolean(),
});
export const v2OptionsSchema = z.object({
  provinces: z.array(
    z.object({
      code: z.string(),
      name: z.string(),
      status: z.enum(["CURRENT", "FORMER"]),
      // Current province a former one now belongs to, when the server knows it.
      currentName: z.string().nullish(),
    }),
  ),
  provinceAliases: z.array(z.object({ alias: z.string(), code: z.string() })),
  languages: z.array(z.object({ code: z.string(), label: z.string() })),
  domains: z.array(z.object({ code: z.string(), label: z.string() })),
});
const bestExperienceSchema = z.object({
  id: z.uuid(),
  companyId: idSchema.nullable(),
  companyRaw: z.string().nullable(),
  companyName: z.string().nullable(),
  parentCompanyName: z.string().nullable(),
  titleId: idSchema.nullable(),
  titleRaw: z.string().nullable(),
  titleName: z.string().nullable(),
  startDate: z.iso.date().nullable(),
  endDate: z.iso.date().nullable(),
});
const matchKindSchema = z.enum([
  "TITLE",
  "COMPANY",
  "PRODUCT",
  "DOMAIN",
  "FREE_TEXT",
]);
export const v2SearchSchema = z.object({
  content: z.array(
    z.object({
      id: idSchema,
      fullName: z.string().nullable(),
      group: z.enum(["EXACT", "EQUIVALENT", "PARTIAL", "UNKNOWN"]),
      // Older servers omit the partial-match breakdown.
      matchedKinds: z.array(matchKindSchema).default([]),
      missingKinds: z.array(matchKindSchema).default([]),
      score: z.number(),
      bestExperience: bestExperienceSchema.nullable(),
      matches: z.array(
        z.object({
          criterion: z.enum([
            "TITLE",
            "COMPANY",
            "PRODUCT",
            "DOMAIN",
            "FREE_TEXT",
          ]),
          kind: z.enum([
            "EXACT",
            "ALIAS",
            "EQUIVALENT",
            "COMPANY_NAME_FAMILY",
            "DIRECT",
            "GROUP",
            "FUZZY",
            "INDUSTRY",
            "REFERENCE",
            "SUMMARY",
            "OBJECTIVE",
          ]),
          score: z.number(),
          value: z.union([
            z.number().int().refine(Number.isSafeInteger),
            z.string(),
          ]),
          evidence: z.object({
            experienceId: z.uuid().nullable(),
            productId: idSchema.nullable(),
            field: z.enum([
              "TITLE",
              "COMPANY",
              "PRODUCT_NAME",
              "PRODUCT_DOMAIN",
              "COMPANY_INDUSTRY",
              "SUMMARY",
              "OBJECTIVE",
              "ABOUT",
              "REFERENCE_TITLE",
            ]),
            documentId: idSchema.nullable(),
          }),
        }),
      ),
      unknown: z.array(
        z.enum([
          "PRODUCT",
          "DOMAIN",
          "PROVINCE",
          "BIRTH_YEAR",
          "GENDER",
          "LANGUAGES",
        ]),
      ),
      province: z
        .object({
          code: z.string().nullish(),
          name: z.string().nullable(),
          source: z.enum(["LOCATION", "HOMETOWN"]),
        })
        .nullable(),
      aiSuggested: z.boolean(),
      viaReference: z.boolean(),
    }),
  ),
  nextCursor: z.string().nullable(),
  hasNext: z.boolean(),
});
export const v2PersonSchema = z.object({
  mode: z.enum(["NAME", "PHONE", "EMAIL"]),
  content: z.array(
    z.object({
      id: idSchema,
      fullName: z.string().nullable(),
      bestTitle: z.string().nullable(),
      bestCompany: z.string().nullable(),
    }),
  ),
});
export type SearchChoice = z.infer<typeof searchChoiceSchema>;
export type SearchChip = z.infer<typeof v2ChipSchema>;
export type SearchV2Request = {
  position: {
    titles: { ids: number[]; equivalent: boolean };
    companies: { ids: number[]; includeGroup: boolean };
    products: { text: string[]; domains: string[] };
    freeText: string[];
  };
  filters: {
    provinces?: string[];
    birthYear?: { from?: number; to?: number };
    gender?: "MALE" | "FEMALE";
    languages?: string[];
  };
  cursor: string | null;
};
export type SearchV2Row = z.infer<typeof v2SearchSchema>["content"][number];
export type SearchV2Options = z.infer<typeof v2OptionsSchema>;
