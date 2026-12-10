# CANDIDATE.REFERENCES

## Description

Người tham chiếu ghi trong CV của ứng viên, theo từng tài liệu nguồn.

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
| NAME_RAW | text |  | true |  |  | Họ tên người tham chiếu nguyên văn, chuẩn Unicode NFC. |
| NAME_FOLDED | text |  | true |  |  | Họ tên người tham chiếu chuẩn hóa bằng Fold. |
| TITLE_RAW | text |  | true |  |  | Chức danh người tham chiếu nguyên văn, chuẩn Unicode NFC. |
| TITLE_FOLDED | text |  | true |  |  | Chức danh người tham chiếu chuẩn hóa bằng Fold. |
| COMPANY_RAW | text |  | true |  |  | Công ty người tham chiếu nguyên văn, chuẩn Unicode NFC. |
| COMPANY_FOLDED | text |  | true |  |  | Công ty người tham chiếu chuẩn hóa bằng Fold. |
| RELATION_RAW | text |  | true |  |  | Quan hệ với ứng viên nguyên văn khi CV ghi rõ; không suy từ chức danh. |
| RELATION_CODE | varchar(16) |  | true |  |  | Mã quan hệ chuẩn hóa tất định từ RELATION_RAW; trống khi không có quan hệ. |
| EMAIL | varchar(255) |  | true |  |  | Email người tham chiếu đã kiểm tra định dạng. |
| PHONE | varchar(50) |  | true |  |  | Số điện thoại người tham chiếu đã kiểm tra định dạng. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_REFERENCES_ANY_VALUE | CHECK | CHECK ((("NAME_RAW" IS NOT NULL) OR ("TITLE_RAW" IS NOT NULL) OR ("COMPANY_RAW" IS NOT NULL) OR ("EMAIL" IS NOT NULL) OR ("PHONE" IS NOT NULL))) |
| CK_REFERENCES_COMPANY_PAIR | CHECK | CHECK ((("COMPANY_RAW" IS NULL) = ("COMPANY_FOLDED" IS NULL))) |
| CK_REFERENCES_COMPANY_RAW | CHECK | CHECK (("COMPANY_RAW" ~ '[^[:space:]]'::text)) |
| CK_REFERENCES_EMAIL | CHECK | CHECK ((("EMAIL")::text ~ '[^[:space:]]'::text)) |
| CK_REFERENCES_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_REFERENCES_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_REFERENCES_NAME_PAIR | CHECK | CHECK ((("NAME_RAW" IS NULL) = ("NAME_FOLDED" IS NULL))) |
| CK_REFERENCES_NAME_RAW | CHECK | CHECK (("NAME_RAW" ~ '[^[:space:]]'::text)) |
| CK_REFERENCES_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_REFERENCES_PHONE | CHECK | CHECK ((("PHONE")::text ~ '[^[:space:]]'::text)) |
| CK_REFERENCES_RELATION_CODE | CHECK | CHECK ((("RELATION_CODE")::text = ANY ((ARRAY['DIRECT_MANAGER'::character varying, 'MANAGER'::character varying, 'SUBORDINATE'::character varying, 'COLLEAGUE'::character varying, 'CLIENT'::character varying, 'PARTNER'::character varying, 'TEACHER'::character varying, 'FRIEND'::character varying, 'OTHER'::character varying])::text[]))) |
| CK_REFERENCES_RELATION_PAIR | CHECK | CHECK ((("RELATION_RAW" IS NULL) = ("RELATION_CODE" IS NULL))) |
| CK_REFERENCES_RELATION_RAW | CHECK | CHECK (("RELATION_RAW" ~ '[^[:space:]]'::text)) |
| CK_REFERENCES_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| CK_REFERENCES_TITLE_PAIR | CHECK | CHECK ((("TITLE_RAW" IS NULL) = ("TITLE_FOLDED" IS NULL))) |
| CK_REFERENCES_TITLE_RAW | CHECK | CHECK (("TITLE_RAW" ~ '[^[:space:]]'::text)) |
| FK_REFERENCES_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_REFERENCES_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_REFERENCES_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| PK_REFERENCES | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_REFERENCES | CREATE UNIQUE INDEX "PK_REFERENCES" ON "CANDIDATE"."REFERENCES" USING btree ("ID") |
| IX_REFERENCES_CANDIDATE_DOCUMENT | CREATE INDEX "IX_REFERENCES_CANDIDATE_DOCUMENT" ON "CANDIDATE"."REFERENCES" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |
| IX_REFERENCES_TITLE_TRGM | CREATE INDEX "IX_REFERENCES_TITLE_TRGM" ON "CANDIDATE"."REFERENCES" USING gin ("TITLE_FOLDED" gin_trgm_ops) WHERE (NOT "DELETED") |

## Relations

```mermaid
erDiagram

"CANDIDATE.REFERENCES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.REFERENCES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.REFERENCES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"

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
