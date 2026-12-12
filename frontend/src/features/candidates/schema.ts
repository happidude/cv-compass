import { z } from "zod";
import { idSchema, countSchema } from "../../shared/schema";
export const evidenceSchema = z.object({
  extractionId: idSchema,
  page: z.number().int().positive(),
  start: z.number().int().nonnegative(),
  end: z.number().int().positive(),
  text: z.string(),
});
const dateSchema = z.object({
  year: z.number().int(),
  month: z.number().int().nullable(),
  day: z.number().int().nullable(),
  precision: z.enum(["YEAR", "MONTH", "DAY"]),
});
const evidence = z.array(evidenceSchema).optional();
export const experienceDataSchema = z
  .object({
    company: z.object({
      raw: z.string().nullable(),
      normalized: z.string().nullable().optional(),
      industryCodes: z.array(z.string()).optional(),
      industryBasis: z.string().nullable().optional(),
      evidence,
    }),
    title: z.object({
      raw: z.string().nullable(),
      canonical: z.string().nullable().optional(),
      functionCodes: z.array(z.string()).optional(),
      seniorityCode: z.string().nullable().optional(),
      alternatives: z.array(z.string()).optional(),
      evidence,
    }),
    period: z.object({
      start: dateSchema.nullable().optional(),
      end: dateSchema.nullable().optional(),
      ongoingAsStated: z.boolean(),
      state: z.string(),
      alternatives: z.array(z.unknown()).optional(),
      evidence,
    }),
    countInTotal: z.boolean().optional(),
    descriptionRaw: z.string().nullable().optional(),
    descriptionEvidence: evidence,
    evidence,
    issues: z
      .array(z.object({ code: z.string(), field: z.string(), evidence }))
      .optional(),
  })
  .passthrough();
export type ExperienceData = z.infer<typeof experienceDataSchema>;
export const basicSchema = z.object({
  fullName: z.string().nullable().optional(),
  email: z.string().nullable().optional(),
  phone: z.string().nullable().optional(),
  location: z.string().nullable().optional(),
  summary: z.string().nullable().optional(),
  gender: z.string().nullable().optional(),
  dateOfBirth: z.string().nullable().optional(),
  objective: z.string().nullable().optional(),
  hometown: z.string().nullable().optional(),
  hometownProvince: z.string().nullable().optional(),
  locationProvince: z.string().nullable().optional(),
});
export const personalFieldSchema = z
  .object({
    enabled: z.boolean().optional(),
    raw: z.string().nullable().optional(),
    normalized: z.string().nullable().optional(),
    state: z.enum(["PROPOSED", "NOT_FOUND", "INVALID", "AMBIGUOUS"]).optional(),
    alternatives: z
      .array(
        z.object({
          raw: z.string(),
          normalized: z.string().nullable(),
          evidence: z.array(evidenceSchema),
        }),
      )
      .optional(),
    evidence: z.array(evidenceSchema).optional(),
    issues: z
      .array(
        z.object({
          code: z.string(),
          field: z.string(),
          evidence: z.array(evidenceSchema).optional(),
        }),
      )
      .optional(),
    documentId: idSchema.nullable().optional(),
    resultId: idSchema.nullable().optional(),
    configRevision: z.string().optional(),
    origin: z.string().optional(),
    reviewState: z.string().optional(),
  })
  .passthrough();
export const personalInfoSchema = z.object({
  schemaVersion: z.literal(1),
  fields: z.object({
    fullName: personalFieldSchema.optional(),
    email: personalFieldSchema.optional(),
    phone: personalFieldSchema.optional(),
    location: personalFieldSchema.optional(),
    summary: personalFieldSchema.optional(),
    gender: personalFieldSchema.optional(),
    dateOfBirth: personalFieldSchema.optional(),
    objective: personalFieldSchema.optional(),
    hometown: personalFieldSchema.optional(),
  }),
});
export type PersonalInfo = z.infer<typeof personalInfoSchema>;
export type Basic = z.infer<typeof basicSchema>;
// Evidence of one extended value: a text span, or a link annotation (no offsets).
const itemSpanSchema = z.object({
  extractionId: idSchema,
  page: z.number().int().positive(),
  start: z.number().int().nonnegative().optional(),
  end: z.number().int().positive().optional(),
  text: z.string().nullish(),
  source: z.string().optional(),
});
// Merged read view: column values are flattened beside these fields.
export const extendedItemSchema = z
  .object({
    id: idSchema,
    state: z.string(),
    origin: z.string(),
    documentSource: z
      .enum(["IMPORT", "UPLOAD"])
      .nullable()
      .optional()
      .catch(null),
    autoApproved: z.boolean().optional().catch(false),
    documentId: idSchema.nullable().optional(),
    resultId: idSchema.nullable().optional(),
    evidence: z
      // A malformed span drops only itself, never the whole profile.
      .record(z.string(), itemSpanSchema.nullable().catch(null))
      .nullable()
      .optional(),
  })
  .catchall(z.unknown());
export type ExtendedItem = z.infer<typeof extendedItemSchema>;
const items = z.array(extendedItemSchema);
const extendedSchema = z.object({
  products: items,
  skills: items,
  educations: items,
  languages: items,
  certificates: items,
});
const templateSchema = z.object({
  references: items,
  referencesOnRequest: z.boolean(),
  achievements: items,
  salaries: z.object({
    current: extendedItemSchema.nullable().optional(),
    expected: extendedItemSchema.nullable().optional(),
  }),
  links: items,
});
const experienceSummarySchema = z.object({
  totalMonths: countSchema,
  countedIds: z.array(z.uuid()),
  skipped: z.array(z.object({ id: z.uuid(), reason: z.string() })),
  ongoingReferenceDates: z.array(z.iso.date()),
  hasYearOnlyPeriods: z.boolean(),
});
export type ExperienceSummary = z.infer<typeof experienceSummarySchema>;
export const profileSchema = z.object({
  id: idSchema,
  version: countSchema,
  basic: basicSchema,
  basicState: z.string(),
  basicOrigin: z.string(),
  basicSource: z.enum(["IMPORT", "UPLOAD"]).nullable().optional().catch(null),
  basicAutoApproved: z.boolean().optional().catch(false),
  extensions: z
    .object({ personalInfo: personalInfoSchema.optional() })
    .catchall(z.unknown()),
  experiences: z.array(
    z.object({
      id: z.uuid(),
      state: z.string(),
      origin: z.string(),
      documentSource: z
        .enum(["IMPORT", "UPLOAD"])
        .nullable()
        .optional()
        .catch(null),
      autoApproved: z.boolean().optional().catch(false),
      documentId: idSchema.nullable(),
      resultId: idSchema.nullable(),
      data: experienceDataSchema,
    }),
  ),
  documents: z.array(
    z.object({ id: idSchema, filename: z.string(), importedAt: z.string() }),
  ),
  experienceSummary: experienceSummarySchema.optional(),
  // Defaults only cover payloads from before these blocks existed.
  extended: extendedSchema.default(() => ({
    products: [],
    skills: [],
    educations: [],
    languages: [],
    certificates: [],
  })),
  template: templateSchema.default(() => ({
    references: [],
    referencesOnRequest: false,
    achievements: [],
    salaries: { current: null, expected: null },
    links: [],
  })),
});
export const pageSchema = z.object({
  content: z.array(
    z.object({
      id: idSchema,
      version: countSchema,
      fullName: z.string().nullable(),
      basicState: z.string(),
      importedAt: z.string(),
      sourceFilename: z.string().nullable().optional(),
    }),
  ),
  hasNext: z.boolean(),
  nextBeforeId: idSchema.nullable(),
});
const proposalBase = z.object({
  id: z.uuid(),
  documentId: idSchema,
  resultId: idSchema,
});
export const proposalsSchema = z.array(
  z.union([
    proposalBase.extend({
      kind: z.literal("EXPERIENCE").default("EXPERIENCE"),
      data: experienceDataSchema,
    }),
    proposalBase.extend({
      kind: z.literal("PERSONAL_INFO"),
      data: z.object({
        patch: basicSchema,
        metadata: personalInfoSchema,
        referencesOnRequest: z.boolean().optional(),
      }),
    }),
    proposalBase.extend({
      kind: z.literal("EXTENDED"),
      // Items keep the raw parser shape; they are only shown, never written back.
      data: z.object({
        section: z.string(),
        items: z.array(z.record(z.string(), z.unknown())),
      }),
    }),
  ]),
);
export type Proposal = z.infer<typeof proposalsSchema>[number];
export const historySchema = z.array(
  z.object({
    id: idSchema,
    version: countSchema,
    actor: z.string(),
    action: z.string(),
    actionLabel: z.string().nullish(),
    changes: z
      .array(
        z.object({
          section: z.string().nullish(),
          field: z.string().nullish(),
          label: z.string().nullish(),
          before: z.unknown().optional(),
          after: z.unknown().optional(),
        }),
      )
      .nullish(),
    before: z.unknown(),
    after: z.unknown(),
    at: z.string(),
  }),
);
export type Profile = z.infer<typeof profileSchema>;

const searchCompanySchema = z.object({
  id: idSchema,
  name: z.string(),
  parentName: z.string().nullable(),
});
export const companySuggestionsSchema = z.array(searchCompanySchema);
const searchOptionSchema = z.object({ code: z.string(), label: z.string() });
export const searchOptionsSchema = z.object({
  FUNCTION: z.array(searchOptionSchema),
  SENIORITY: z.array(searchOptionSchema),
  SCOPE: z.array(searchOptionSchema),
  INDUSTRY: z.array(searchOptionSchema),
  provinces: z.array(z.string()),
});
export const searchPageSchema = z.object({
  content: z.array(
    z.object({
      id: idSchema,
      fullName: z.string().nullable(),
      currentTitle: z
        .object({ id: idSchema, name: z.string(), aiNormalized: z.boolean() })
        .nullable(),
      currentCompany: searchCompanySchema
        .extend({ aiNormalized: z.boolean() })
        .nullable(),
      province: z.string().nullable(),
      totalExperienceMonths: countSchema.nullable(),
      experienceEstimated: z.literal(true),
      score: z.number().finite(),
      matchReasons: z.array(z.string()),
      matchedCompany: z.object({ id: idSchema, name: z.string() }).nullable(),
    }),
  ),
  nextCursor: z.string().nullable(),
  hasNext: z.boolean(),
});
export type SearchResult = z.infer<typeof searchPageSchema>["content"][number];
export type SearchOptions = z.infer<typeof searchOptionsSchema>;

export {
  v2SuggestSchema,
  v2ParseSchema,
  v2OptionsSchema,
  v2SearchSchema,
  v2PersonSchema,
} from "./search-v2-schema";
