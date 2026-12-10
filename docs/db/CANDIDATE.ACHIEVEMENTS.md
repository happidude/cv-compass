# CANDIDATE.ACHIEVEMENTS

## Description

Thành tích và khóa đào tạo ghi trong CV của ứng viên, theo từng tài liệu nguồn.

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
| KIND | varchar(16) |  | false |  |  | Loại mục: thành tích hoặc khóa đào tạo. |
| NAME_RAW | text |  | false |  |  | Tên thành tích hoặc khóa đào tạo nguyên văn, chuẩn Unicode NFC. |
| NAME_FOLDED | text |  | false |  |  | Tên chuẩn hóa bằng Fold để đối chiếu. |
| ORGANIZATION_RAW | text |  | true |  |  | Tổ chức cấp hoặc đơn vị đào tạo nguyên văn. |
| YEAR | smallint |  | true |  |  | Năm nhận hoặc hoàn thành, chỉ khi CV ghi rõ bốn chữ số. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_ACHIEVEMENTS_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_ACHIEVEMENTS_KIND | CHECK | CHECK ((("KIND")::text = ANY ((ARRAY['ACHIEVEMENT'::character varying, 'TRAINING'::character varying])::text[]))) |
| CK_ACHIEVEMENTS_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_ACHIEVEMENTS_NAME_PAIR | CHECK | CHECK ((("NAME_RAW" IS NULL) = ("NAME_FOLDED" IS NULL))) |
| CK_ACHIEVEMENTS_NAME_RAW | CHECK | CHECK (("NAME_RAW" ~ '[^[:space:]]'::text)) |
| CK_ACHIEVEMENTS_ORGANIZATION_RAW | CHECK | CHECK (("ORGANIZATION_RAW" ~ '[^[:space:]]'::text)) |
| CK_ACHIEVEMENTS_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_ACHIEVEMENTS_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| CK_ACHIEVEMENTS_YEAR | CHECK | CHECK ((("YEAR" >= 1950) AND ("YEAR" <= 2100))) |
| FK_ACHIEVEMENTS_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_ACHIEVEMENTS_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_ACHIEVEMENTS_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| PK_ACHIEVEMENTS | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_ACHIEVEMENTS | CREATE UNIQUE INDEX "PK_ACHIEVEMENTS" ON "CANDIDATE"."ACHIEVEMENTS" USING btree ("ID") |
| IX_ACHIEVEMENTS_CANDIDATE_DOCUMENT | CREATE INDEX "IX_ACHIEVEMENTS_CANDIDATE_DOCUMENT" ON "CANDIDATE"."ACHIEVEMENTS" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |
| UQ_ACHIEVEMENTS_ACTIVE | CREATE UNIQUE INDEX "UQ_ACHIEVEMENTS_ACTIVE" ON "CANDIDATE"."ACHIEVEMENTS" USING btree ("CANDIDATE_ID", "DOCUMENT_ID", "KIND", "NAME_FOLDED") NULLS NOT DISTINCT WHERE (NOT "DELETED") |

## Relations

```mermaid
erDiagram

"CANDIDATE.ACHIEVEMENTS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.ACHIEVEMENTS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.ACHIEVEMENTS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"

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
