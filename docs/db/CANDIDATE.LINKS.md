# CANDIDATE.LINKS

## Description

Liên kết ghi trong CV của ứng viên (chữ hoặc annotation), theo từng tài liệu nguồn.

## Columns

| Name | Type | Default | Nullable | Children | Parents | Comment |
| ---- | ---- | ------- | -------- | -------- | ------- | ------- |
| ID | bigint |  | false |  |  | Khóa chính tự sinh của mục dữ liệu. |
| CANDIDATE_ID | bigint |  | false |  | [CANDIDATE.PROFILES](CANDIDATE.PROFILES.md) | Ứng viên sở hữu mục dữ liệu trong hồ sơ. |
| EVIDENCE | jsonb | '{}'::jsonb | false |  |  | Bằng chứng JSON theo trường {extractionId,page,start,end,text}, liên kết về đoạn trích gốc. |
| STATE | varchar(16) |  | false |  |  | Trạng thái chưa xác minh, đã xác nhận hoặc đã sửa. |
| ORIGIN | varchar(8) |  | false |  |  | Nguồn tạo từ mapping hoặc người dùng. |
| DOCUMENT_ID | bigint |  | true |  | [INGESTION.DOCUMENTS](INGESTION.DOCUMENTS.md) | Tài liệu nguồn; có thể trống khi người dùng thêm tay. |
| RESULT_ID | bigint |  | true |  | [MAPPING.RESULTS](MAPPING.RESULTS.md) | Kết quả mapping nguồn khi có. |
| DELETED | boolean | false | false |  |  | Cờ xóa mềm; giữ lại dữ liệu và nguồn gốc. |
| CREATED_AT | timestamp with time zone | CURRENT_TIMESTAMP | false |  |  | Thời điểm tạo mục dữ liệu. |
| UPDATED_AT | timestamp with time zone | CURRENT_TIMESTAMP | false |  |  | Thời điểm cập nhật mục dữ liệu. |
| URL_RAW | text |  | false |  |  | Liên kết nguyên văn như CV ghi. |
| URL_NORMALIZED | text |  | false |  |  | Liên kết đã chuẩn hóa tất định, tối đa 2048 ký tự. |
| KIND | varchar(16) |  | false |  |  | Loại liên kết theo tên miền. |
| SOURCE | varchar(12) |  | true |  |  | Nguồn trích: chữ hoặc annotation; trống khi người dùng thêm tay. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_LINKS_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_LINKS_KIND | CHECK | CHECK ((("KIND")::text = ANY ((ARRAY['LINKEDIN'::character varying, 'GITHUB'::character varying, 'FACEBOOK'::character varying, 'PORTFOLIO'::character varying, 'OTHER'::character varying])::text[]))) |
| CK_LINKS_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_LINKS_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_LINKS_SOURCE | CHECK | CHECK ((("SOURCE")::text = ANY ((ARRAY['TEXT'::character varying, 'ANNOTATION'::character varying])::text[]))) |
| CK_LINKS_SOURCE_ORIGIN | CHECK | CHECK (((("ORIGIN")::text = 'USER'::text) = ("SOURCE" IS NULL))) |
| CK_LINKS_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| CK_LINKS_URL_NORMALIZED | CHECK | CHECK ((("URL_NORMALIZED" ~ '[^[:space:]]'::text) AND (length("URL_NORMALIZED") <= 2048))) |
| CK_LINKS_URL_RAW | CHECK | CHECK (("URL_RAW" ~ '[^[:space:]]'::text)) |
| FK_LINKS_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_LINKS_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_LINKS_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| PK_LINKS | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_LINKS | CREATE UNIQUE INDEX "PK_LINKS" ON "CANDIDATE"."LINKS" USING btree ("ID") |
| IX_LINKS_CANDIDATE_DOCUMENT | CREATE INDEX "IX_LINKS_CANDIDATE_DOCUMENT" ON "CANDIDATE"."LINKS" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |
| UQ_LINKS_ACTIVE | CREATE UNIQUE INDEX "UQ_LINKS_ACTIVE" ON "CANDIDATE"."LINKS" USING btree ("CANDIDATE_ID", "DOCUMENT_ID", "URL_NORMALIZED") NULLS NOT DISTINCT WHERE (NOT "DELETED") |

## Relations

```mermaid
erDiagram

"CANDIDATE.LINKS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.LINKS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LINKS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"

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
