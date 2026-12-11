# CANDIDATE.EXPERIENCE_PRODUCTS

## Description

Sản phẩm gắn với từng vị trí kinh nghiệm của ứng viên.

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
| EXPERIENCE_ID | uuid |  | false |  |  | [CANDIDATE.EXPERIENCES](CANDIDATE.EXPERIENCES.md) | Vị trí kinh nghiệm gắn với sản phẩm. |
| NAME_RAW | text |  | false |  |  |  | Tên sản phẩm nguyên văn, chuẩn Unicode NFC. |
| NAME_FOLDED | text |  | false |  |  |  | Tên sản phẩm bỏ dấu, chữ thường và gộp khoảng trắng bằng Fold. |
| CLIENT_RAW | text |  | true |  |  |  | Khách hàng nguyên văn, chuẩn Unicode NFC. |
| CLIENT_FOLDED | text |  | true |  |  |  | Khách hàng chuẩn hóa bằng Fold khi có tên nguyên văn. |
| DOMAIN_KIND | varchar(16) |  | true | GENERATED ALWAYS AS 'DOMAIN'::character varying STORED |  | [CATALOG.TAXONOMY_CODES](CATALOG.TAXONOMY_CODES.md) | Loại DOMAIN tự sinh để kiểm tra khóa ngoại bảng mã. |
| DOMAIN_CODE | varchar(64) |  | true |  |  | [CATALOG.TAXONOMY_CODES](CATALOG.TAXONOMY_CODES.md) | Mã lĩnh vực sản phẩm trong bảng mã DOMAIN. |
| DOMAIN_OTHER_LABEL | varchar(40) |  | true |  |  |  | Nhãn lĩnh vực khác khi và chỉ khi mã là OTHER. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_EXPERIENCE_PRODUCTS_CLIENT_PAIR | CHECK | CHECK ((("CLIENT_RAW" IS NULL) = ("CLIENT_FOLDED" IS NULL))) |
| CK_EXPERIENCE_PRODUCTS_CLIENT_RAW | CHECK | CHECK (("CLIENT_RAW" ~ '[^[:space:]]'::text)) |
| CK_EXPERIENCE_PRODUCTS_DOMAIN_OTHER | CHECK | CHECK ((COALESCE((("DOMAIN_CODE")::text = 'OTHER'::text), false) = ("DOMAIN_OTHER_LABEL" IS NOT NULL))) |
| CK_EXPERIENCE_PRODUCTS_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_EXPERIENCE_PRODUCTS_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_EXPERIENCE_PRODUCTS_NAME_PAIR | CHECK | CHECK ((("NAME_RAW" IS NULL) = ("NAME_FOLDED" IS NULL))) |
| CK_EXPERIENCE_PRODUCTS_NAME_RAW | CHECK | CHECK (("NAME_RAW" ~ '[^[:space:]]'::text)) |
| CK_EXPERIENCE_PRODUCTS_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_EXPERIENCE_PRODUCTS_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| FK_EXPERIENCE_PRODUCTS_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_EXPERIENCE_PRODUCTS_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_EXPERIENCE_PRODUCTS_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| FK_EXPERIENCE_PRODUCTS_EXPERIENCE | FOREIGN KEY | FOREIGN KEY ("EXPERIENCE_ID") REFERENCES "CANDIDATE"."EXPERIENCES"("ID") |
| FK_EXPERIENCE_PRODUCTS_DOMAIN | FOREIGN KEY | FOREIGN KEY ("DOMAIN_KIND", "DOMAIN_CODE") REFERENCES "CATALOG"."TAXONOMY_CODES"("KIND", "CODE") |
| PK_EXPERIENCE_PRODUCTS | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_EXPERIENCE_PRODUCTS | CREATE UNIQUE INDEX "PK_EXPERIENCE_PRODUCTS" ON "CANDIDATE"."EXPERIENCE_PRODUCTS" USING btree ("ID") |
| IX_EXPERIENCE_PRODUCTS_CANDIDATE_DOCUMENT | CREATE INDEX "IX_EXPERIENCE_PRODUCTS_CANDIDATE_DOCUMENT" ON "CANDIDATE"."EXPERIENCE_PRODUCTS" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |
| IX_EXPERIENCE_PRODUCTS_EXPERIENCE | CREATE INDEX "IX_EXPERIENCE_PRODUCTS_EXPERIENCE" ON "CANDIDATE"."EXPERIENCE_PRODUCTS" USING btree ("EXPERIENCE_ID") |
| UQ_EXPERIENCE_PRODUCTS_ACTIVE | CREATE UNIQUE INDEX "UQ_EXPERIENCE_PRODUCTS_ACTIVE" ON "CANDIDATE"."EXPERIENCE_PRODUCTS" USING btree ("EXPERIENCE_ID", "NAME_FOLDED") WHERE (NOT "DELETED") |
| IX_EXPERIENCE_PRODUCTS_NAME_TRGM | CREATE INDEX "IX_EXPERIENCE_PRODUCTS_NAME_TRGM" ON "CANDIDATE"."EXPERIENCE_PRODUCTS" USING gin ("NAME_FOLDED" gin_trgm_ops) WHERE (NOT "DELETED") |
| IX_EXPERIENCE_PRODUCTS_DOMAIN | CREATE INDEX "IX_EXPERIENCE_PRODUCTS_DOMAIN" ON "CANDIDATE"."EXPERIENCE_PRODUCTS" USING btree ("DOMAIN_CODE") WHERE (NOT "DELETED") |

## Relations

```mermaid
erDiagram

"CANDIDATE.EXPERIENCE_PRODUCTS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--|| "CANDIDATE.EXPERIENCES" : "FOREIGN KEY (#quot;EXPERIENCE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;EXPERIENCES#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "CATALOG.TAXONOMY_CODES" : "FOREIGN KEY (#quot;DOMAIN_KIND#quot;, #quot;DOMAIN_CODE#quot;) REFERENCES #quot;CATALOG#quot;.#quot;TAXONOMY_CODES#quot;(#quot;KIND#quot;, #quot;CODE#quot;)"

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
"CATALOG.TAXONOMY_CODES" {
  varchar_16_ KIND
  varchar_64_ CODE
  text LABEL_VI
  varchar_32_ TAXONOMY_VERSION
  boolean ACTIVE
}
```

---

> Generated by [tbls](https://github.com/k1LoW/tbls)
