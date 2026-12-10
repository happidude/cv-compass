# CANDIDATE.SALARIES

## Description

Mức lương hiện tại hoặc mong muốn ghi trong CV của ứng viên, theo từng tài liệu nguồn.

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
| KIND | varchar(16) |  | false |  |  | Loại lương: hiện tại hoặc mong muốn. |
| RAW | text |  | false |  |  | Mức lương nguyên văn như CV ghi. |
| MIN_AMOUNT | numeric(18,2) |  | true |  |  | Mức thấp nhất đã chuẩn hóa; trống khi không chắc chắn. |
| MAX_AMOUNT | numeric(18,2) |  | true |  |  | Mức cao nhất đã chuẩn hóa; trống khi không chắc chắn. |
| CURRENCY | character(3) |  | true |  |  | Mã tiền tệ ISO gồm ba chữ hoa; trống khi không rõ. |
| PERIOD | varchar(8) |  | true |  |  | Kỳ lương theo tháng, năm hoặc giờ; trống khi CV không ghi. |
| TAX_BASIS | varchar(8) |  | true |  |  | Cơ sở thuế gộp (GROSS) hoặc thực nhận (NET); trống khi không ghi. |
| NEGOTIABLE | boolean | false | false |  |  | Cờ lương thỏa thuận. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_SALARIES_CURRENCY | CHECK | CHECK (("CURRENCY" ~ '^[A-Z]{3}$'::text)) |
| CK_SALARIES_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_SALARIES_KIND | CHECK | CHECK ((("KIND")::text = ANY ((ARRAY['CURRENT'::character varying, 'EXPECTED'::character varying])::text[]))) |
| CK_SALARIES_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_SALARIES_MAX_AMOUNT | CHECK | CHECK (("MAX_AMOUNT" >= (0)::numeric)) |
| CK_SALARIES_MIN_AMOUNT | CHECK | CHECK (("MIN_AMOUNT" >= (0)::numeric)) |
| CK_SALARIES_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_SALARIES_PERIOD | CHECK | CHECK ((("PERIOD")::text = ANY ((ARRAY['MONTH'::character varying, 'YEAR'::character varying, 'HOUR'::character varying])::text[]))) |
| CK_SALARIES_RANGE | CHECK | CHECK ((("MIN_AMOUNT" IS NULL) OR ("MAX_AMOUNT" IS NULL) OR ("MIN_AMOUNT" <= "MAX_AMOUNT"))) |
| CK_SALARIES_RAW | CHECK | CHECK (("RAW" ~ '[^[:space:]]'::text)) |
| CK_SALARIES_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| CK_SALARIES_TAX_BASIS | CHECK | CHECK ((("TAX_BASIS")::text = ANY ((ARRAY['GROSS'::character varying, 'NET'::character varying])::text[]))) |
| FK_SALARIES_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_SALARIES_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_SALARIES_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| PK_SALARIES | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_SALARIES | CREATE UNIQUE INDEX "PK_SALARIES" ON "CANDIDATE"."SALARIES" USING btree ("ID") |
| IX_SALARIES_CANDIDATE_DOCUMENT | CREATE INDEX "IX_SALARIES_CANDIDATE_DOCUMENT" ON "CANDIDATE"."SALARIES" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |
| UQ_SALARIES_ACTIVE | CREATE UNIQUE INDEX "UQ_SALARIES_ACTIVE" ON "CANDIDATE"."SALARIES" USING btree ("CANDIDATE_ID", "DOCUMENT_ID", "KIND") NULLS NOT DISTINCT WHERE (NOT "DELETED") |

## Relations

```mermaid
erDiagram

"CANDIDATE.SALARIES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.SALARIES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SALARIES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"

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
