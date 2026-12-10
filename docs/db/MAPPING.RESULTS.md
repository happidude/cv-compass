# MAPPING.RESULTS

## Description

Kết quả ánh xạ bất biến cùng phiên bản cấu trúc và chất lượng.

## Columns

| Name | Type | Default | Nullable | Children | Parents | Comment |
| ---- | ---- | ------- | -------- | -------- | ------- | ------- |
| ID | bigint |  | false | [CANDIDATE.EXPERIENCES](CANDIDATE.EXPERIENCES.md) [CANDIDATE.PUBLICATIONS](CANDIDATE.PUBLICATIONS.md) [CANDIDATE.EXPERIENCE_PRODUCTS](CANDIDATE.EXPERIENCE_PRODUCTS.md) [CANDIDATE.SKILLS](CANDIDATE.SKILLS.md) [CANDIDATE.EDUCATIONS](CANDIDATE.EDUCATIONS.md) [CANDIDATE.LANGUAGES](CANDIDATE.LANGUAGES.md) [CANDIDATE.CERTIFICATES](CANDIDATE.CERTIFICATES.md) [CANDIDATE.REFERENCES](CANDIDATE.REFERENCES.md) [CANDIDATE.ACHIEVEMENTS](CANDIDATE.ACHIEVEMENTS.md) [CANDIDATE.SALARIES](CANDIDATE.SALARIES.md) [CANDIDATE.LINKS](CANDIDATE.LINKS.md) |  | Khóa chính của kết quả ánh xạ. |
| JOB_ID | bigint |  | false |  | [MAPPING.JOBS](MAPPING.JOBS.md) | Khóa ngoại tới công việc tạo kết quả ánh xạ. |
| SCHEMA_VERSION | integer |  | false |  |  |  |
| QUALITY | varchar(24) |  | false |  |  | Mức chất lượng của kết quả ánh xạ. |
| DIGEST | character(64) |  | false |  |  |  |
| RESULT | jsonb |  | false |  |  |  |
| CREATED_AT | timestamp with time zone | CURRENT_TIMESTAMP | false |  |  |  |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_MAPPING_RESULT_SCHEMA | CHECK | CHECK (("SCHEMA_VERSION" = ANY (ARRAY[1, 2, 3, 4, 5]))) |
| CV_MAPPING_RESULTS_DIGEST_check | CHECK | CHECK ((("DIGEST")::text ~ '^[0-9a-f]{64}$'::text)) |
| CV_MAPPING_RESULTS_QUALITY_check | CHECK | CHECK ((("QUALITY")::text = ANY ((ARRAY['NEEDS_REVIEW'::character varying, 'UNSUPPORTED_INPUT'::character varying])::text[]))) |
| CV_MAPPING_RESULTS_RESULT_check | CHECK | CHECK ((jsonb_typeof("RESULT") = 'object'::text)) |
| CV_MAPPING_RESULTS_JOB_ID_fkey | FOREIGN KEY | FOREIGN KEY ("JOB_ID") REFERENCES "MAPPING"."JOBS"("ID") |
| CV_MAPPING_RESULTS_pkey | PRIMARY KEY | PRIMARY KEY ("ID") |
| CV_MAPPING_RESULTS_JOB_ID_key | UNIQUE | UNIQUE ("JOB_ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| CV_MAPPING_RESULTS_pkey | CREATE UNIQUE INDEX "CV_MAPPING_RESULTS_pkey" ON "MAPPING"."RESULTS" USING btree ("ID") |
| CV_MAPPING_RESULTS_JOB_ID_key | CREATE UNIQUE INDEX "CV_MAPPING_RESULTS_JOB_ID_key" ON "MAPPING"."RESULTS" USING btree ("JOB_ID") |

## Triggers

| Name | Definition |
| ---- | ---------- |
| TR_MAPPING_RESULT_IMMUTABLE | CREATE TRIGGER "TR_MAPPING_RESULT_IMMUTABLE" BEFORE DELETE OR UPDATE ON "MAPPING"."RESULTS" FOR EACH ROW EXECUTE FUNCTION protect_mapping_result() |

## Relations

```mermaid
erDiagram

"CANDIDATE.EXPERIENCES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.PUBLICATIONS" |o--|| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SKILLS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EDUCATIONS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LANGUAGES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.CERTIFICATES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.REFERENCES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.ACHIEVEMENTS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SALARIES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LINKS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"MAPPING.RESULTS" |o--|| "MAPPING.JOBS" : "FOREIGN KEY (#quot;JOB_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;JOBS#quot;(#quot;ID#quot;)"

"MAPPING.RESULTS" {
  bigint ID
  bigint JOB_ID FK
  integer SCHEMA_VERSION
  varchar_24_ QUALITY
  character_64_ DIGEST
  jsonb RESULT
  timestamp_with_time_zone CREATED_AT
}
"CANDIDATE.EXPERIENCES" {
  uuid ID
  bigint CANDIDATE_ID FK
  text COMPANY_RAW
  text COMPANY_NORMALIZED
  text TITLE_RAW
  date START_DATE
  varchar_5_ START_PRECISION
  date END_DATE
  varchar_5_ END_PRECISION
  boolean ONGOING_AS_STATED
  jsonb FUNCTION_CODES
  jsonb INDUSTRY_CODES
  varchar_64_ SENIORITY_CODE
  text DESCRIPTION_RAW
  jsonb DATA
  integer DATA_SCHEMA_VERSION
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  bigint COMPANY_ID FK
  varchar_8_ COMPANY_KIND FK
  bigint TITLE_ID FK
  varchar_8_ TITLE_KIND FK
  varchar_64_ SCOPE_CODE
  varchar_8_ NORMALIZATION_ORIGIN
}
"CANDIDATE.PUBLICATIONS" {
  bigint RESULT_ID FK
  bigint CANDIDATE_ID FK
  bigint DOCUMENT_ID FK
  bigint EXTRACTION_ID
  bigint CONFIG_ID
  varchar_20_ STATUS
  timestamp_with_time_zone CREATED_AT
  varchar_40_ REASON_CODE
}
"CANDIDATE.EXPERIENCE_PRODUCTS" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  uuid EXPERIENCE_ID FK
  text NAME_RAW
  text NAME_FOLDED
  text CLIENT_RAW
  text CLIENT_FOLDED
  varchar_16_ DOMAIN_KIND FK
  varchar_64_ DOMAIN_CODE FK
  varchar_40_ DOMAIN_OTHER_LABEL
}
"CANDIDATE.SKILLS" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  text NAME_RAW
  text NAME_FOLDED
}
"CANDIDATE.EDUCATIONS" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  text SCHOOL_RAW
  text SCHOOL_FOLDED
  text DEGREE_RAW
  varchar_16_ DEGREE_LEVEL
  text MAJOR_RAW
  text MAJOR_FOLDED
  date START_DATE
  varchar_5_ START_PRECISION
  date END_DATE
  varchar_5_ END_PRECISION
}
"CANDIDATE.LANGUAGES" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  text LANGUAGE_RAW
  text LANGUAGE_FOLDED
  character_2_ LANGUAGE_CODE
  text LEVEL_RAW
  text LANGUAGE_KEY
}
"CANDIDATE.CERTIFICATES" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  text NAME_RAW
  text NAME_FOLDED
  text ISSUER_RAW
  smallint YEAR
}
"CANDIDATE.REFERENCES" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  text NAME_RAW
  text NAME_FOLDED
  text TITLE_RAW
  text TITLE_FOLDED
  text COMPANY_RAW
  text COMPANY_FOLDED
  text RELATION_RAW
  varchar_16_ RELATION_CODE
  varchar_255_ EMAIL
  varchar_50_ PHONE
}
"CANDIDATE.ACHIEVEMENTS" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  varchar_16_ KIND
  text NAME_RAW
  text NAME_FOLDED
  text ORGANIZATION_RAW
  smallint YEAR
}
"CANDIDATE.SALARIES" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  varchar_16_ KIND
  text RAW
  numeric_18_2_ MIN_AMOUNT
  numeric_18_2_ MAX_AMOUNT
  character_3_ CURRENCY
  varchar_8_ PERIOD
  varchar_8_ TAX_BASIS
  boolean NEGOTIABLE
}
"CANDIDATE.LINKS" {
  bigint ID
  bigint CANDIDATE_ID FK
  jsonb EVIDENCE
  varchar_16_ STATE
  varchar_8_ ORIGIN
  bigint DOCUMENT_ID FK
  bigint RESULT_ID FK
  boolean DELETED
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  text URL_RAW
  text URL_NORMALIZED
  varchar_16_ KIND
  varchar_12_ SOURCE
}
"MAPPING.JOBS" {
  bigint ID
  bigint EXTRACTION_ID FK
  bigint CONFIG_ID FK
  varchar_128_ ENGINE_VERSION
  varchar_20_ STATUS
  integer ATTEMPTS
  uuid TOKEN
  timestamp_with_time_zone LEASE_EXPIRES_AT
  timestamp_with_time_zone HARD_DEADLINE_AT
  character_64_ INPUT_SHA256
  timestamp_with_time_zone NEXT_ATTEMPT_AT
  varchar_40_ ERROR_CODE
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone COMPLETED_AT
  integer MAX_ATTEMPTS
  smallint PRIORITY
  bigint REMAP_RUN_ID FK
}
```

---

> Generated by [tbls](https://github.com/k1LoW/tbls)
