# CANDIDATE.LANGUAGES

## Description

Ngoại ngữ của ứng viên theo từng tài liệu nguồn.

## Columns

| Name | Type | Default | Nullable | Extra Definition | Children | Parents | Comment |
| ---- | ---- | ------- | -------- | ---------------- | -------- | ------- | ------- |
| ID | bigint |  | false |  |  |  | Khóa chính tự sinh của mục dữ liệu. |
| CANDIDATE_ID | bigint |  | false |  |  | [CANDIDATE.PROFILES](CANDIDATE.PROFILES.md) | Ứng viên sở hữu mục dữ liệu trong hồ sơ. |
| EVIDENCE | jsonb | '{}'::jsonb | false |  |  |  | Bằng chứng JSON theo trường {extractionId,page,start,end,text}, liên kết về đoạn trích gốc. |
| STATE | varchar(16) |  | false |  |  |  | Trạng thái chưa xác minh, đã xác nhận hoặc đã sửa. |
| ORIGIN | varchar(8) |  | false |  |  |  | Nguồn tạo từ mapping hoặc người dùng. |
| DOCUMENT_ID | bigint |  | true |  |  | [INGESTION.DOCUMENTS](INGESTION.DOCUMENTS.md) | Tài liệu nguồn; có thể trống khi người dùng thêm tay. |
| RESULT_ID | bigint |  | true |  |  | [MAPPING.RESULTS](MAPPING.RESULTS.md) | Kết quả mapping nguồn khi có. |
| DELETED | boolean | false | false |  |  |  | Cờ xóa mềm; giữ lại dữ liệu và nguồn gốc. |
| CREATED_AT | timestamp with time zone | CURRENT_TIMESTAMP | false |  |  |  | Thời điểm tạo mục dữ liệu. |
| UPDATED_AT | timestamp with time zone | CURRENT_TIMESTAMP | false |  |  |  | Thời điểm cập nhật mục dữ liệu. |
| LANGUAGE_RAW | text |  | false |  |  |  | Tên ngôn ngữ nguyên văn, chuẩn Unicode NFC. |
| LANGUAGE_FOLDED | text |  | false |  |  |  | Tên ngôn ngữ chuẩn hóa bằng Fold để đối chiếu khi chưa có mã. |
| LANGUAGE_CODE | character(2) |  | true |  |  |  | Mã ISO 639-1 viết thường khi xác định được. |
| LEVEL_RAW | text |  | true |  |  |  | Trình độ ngôn ngữ nguyên văn, chuẩn Unicode NFC. |
| LANGUAGE_KEY | text |  | true | GENERATED ALWAYS AS COALESCE("LANGUAGE_CODE", ("LANGUAGE_FOLDED")::bpchar) STORED |  |  | Khóa chống trùng tự sinh từ mã ngôn ngữ hoặc tên chuẩn hóa. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_LANGUAGES_CODE | CHECK | CHECK (("LANGUAGE_CODE" ~ '^[a-z]{2}$'::text)) |
| CK_LANGUAGES_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_LANGUAGES_LANGUAGE_PAIR | CHECK | CHECK ((("LANGUAGE_RAW" IS NULL) = ("LANGUAGE_FOLDED" IS NULL))) |
| CK_LANGUAGES_LANGUAGE_RAW | CHECK | CHECK (("LANGUAGE_RAW" ~ '[^[:space:]]'::text)) |
| CK_LANGUAGES_LEVEL_RAW | CHECK | CHECK (("LEVEL_RAW" ~ '[^[:space:]]'::text)) |
| CK_LANGUAGES_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_LANGUAGES_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_LANGUAGES_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| FK_LANGUAGES_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_LANGUAGES_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_LANGUAGES_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| PK_LANGUAGES | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_LANGUAGES | CREATE UNIQUE INDEX "PK_LANGUAGES" ON "CANDIDATE"."LANGUAGES" USING btree ("ID") |
| IX_LANGUAGES_CANDIDATE_DOCUMENT | CREATE INDEX "IX_LANGUAGES_CANDIDATE_DOCUMENT" ON "CANDIDATE"."LANGUAGES" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |
| UQ_LANGUAGES_ACTIVE | CREATE UNIQUE INDEX "UQ_LANGUAGES_ACTIVE" ON "CANDIDATE"."LANGUAGES" USING btree ("CANDIDATE_ID", "DOCUMENT_ID", "LANGUAGE_KEY") NULLS NOT DISTINCT WHERE (NOT "DELETED") |

## Relations

```mermaid
erDiagram

"CANDIDATE.LANGUAGES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.LANGUAGES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LANGUAGES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"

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
"CANDIDATE.PROFILES" {
  bigint CANDIDATE_ID FK
  bigint VERSION
  varchar_255_ FULL_NAME
  varchar_255_ EMAIL
  varchar_50_ PHONE
  varchar_255_ LOCATION
  text SUMMARY
  jsonb BASIC
  varchar_16_ BASIC_STATE
  varchar_8_ BASIC_ORIGIN
  jsonb EXTENSIONS
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  varchar_64_ LOCATION_PROVINCE
  integer TOTAL_EXPERIENCE_MONTHS
  bigint CURRENT_COMPANY_ID FK
  varchar_8_ CURRENT_COMPANY_KIND FK
  bigint CURRENT_TITLE_ID FK
  varchar_8_ CURRENT_TITLE_KIND FK
  varchar_64_ HOMETOWN_PROVINCE
  boolean REFERENCES_ON_REQUEST
}
"INGESTION.DOCUMENTS" {
  bigint ID
  bigint BATCH_ID FK
  bigint CANDIDATE_ID FK
  varchar_255_ ORIGINAL_FILENAME
  text STORAGE_PATH
  bigint FILE_SIZE
  varchar_100_ MIME_TYPE
  character_64_ SHA256
  varchar_20_ STATUS
  timestamp_with_time_zone CREATED_AT
}
"MAPPING.RESULTS" {
  bigint ID
  bigint JOB_ID FK
  integer SCHEMA_VERSION
  varchar_24_ QUALITY
  character_64_ DIGEST
  jsonb RESULT
  timestamp_with_time_zone CREATED_AT
}
```

---

> Generated by [tbls](https://github.com/k1LoW/tbls)
