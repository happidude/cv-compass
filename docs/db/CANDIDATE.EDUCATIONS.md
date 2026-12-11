# CANDIDATE.EDUCATIONS

## Description

Học vấn của ứng viên, giữ nguyên văn và độ chính xác ngày.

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
| SCHOOL_RAW | text |  | true |  |  | Tên trường nguyên văn, chuẩn Unicode NFC. |
| SCHOOL_FOLDED | text |  | true |  |  | Tên trường chuẩn hóa bằng Fold khi có tên nguyên văn. |
| DEGREE_RAW | text |  | true |  |  | Bằng cấp nguyên văn, chuẩn Unicode NFC. |
| DEGREE_LEVEL | varchar(16) |  | true |  |  | Mã bậc học được suy ra bằng bảng tra xác định. |
| MAJOR_RAW | text |  | true |  |  | Chuyên ngành nguyên văn, chuẩn Unicode NFC. |
| MAJOR_FOLDED | text |  | true |  |  | Chuyên ngành chuẩn hóa bằng Fold khi có nguyên văn. |
| START_DATE | date |  | true |  |  | Ngày bắt đầu theo độ chính xác được lưu kèm. |
| START_PRECISION | varchar(5) |  | true |  |  | Độ chính xác YEAR, MONTH hoặc DAY của ngày bắt đầu. |
| END_DATE | date |  | true |  |  | Ngày kết thúc theo độ chính xác được lưu kèm. |
| END_PRECISION | varchar(5) |  | true |  |  | Độ chính xác YEAR, MONTH hoặc DAY của ngày kết thúc. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_EDUCATIONS_DEGREE_LEVEL | CHECK | CHECK ((("DEGREE_LEVEL")::text = ANY ((ARRAY['VOCATIONAL'::character varying, 'COLLEGE'::character varying, 'ASSOCIATE'::character varying, 'BACHELOR'::character varying, 'ENGINEER'::character varying, 'MASTER'::character varying, 'MBA'::character varying, 'DOCTOR'::character varying, 'OTHER'::character varying])::text[]))) |
| CK_EDUCATIONS_DEGREE_PAIR | CHECK | CHECK ((("DEGREE_RAW" IS NULL) = ("DEGREE_LEVEL" IS NULL))) |
| CK_EDUCATIONS_DEGREE_RAW | CHECK | CHECK (("DEGREE_RAW" ~ '[^[:space:]]'::text)) |
| CK_EDUCATIONS_END_PAIR | CHECK | CHECK ((("END_DATE" IS NULL) = ("END_PRECISION" IS NULL))) |
| CK_EDUCATIONS_END_PRECISION | CHECK | CHECK ((("END_PRECISION")::text = ANY ((ARRAY['YEAR'::character varying, 'MONTH'::character varying, 'DAY'::character varying])::text[]))) |
| CK_EDUCATIONS_EVIDENCE | CHECK | CHECK ((jsonb_typeof("EVIDENCE") = 'object'::text)) |
| CK_EDUCATIONS_MAJOR_PAIR | CHECK | CHECK ((("MAJOR_RAW" IS NULL) = ("MAJOR_FOLDED" IS NULL))) |
| CK_EDUCATIONS_MAJOR_RAW | CHECK | CHECK (("MAJOR_RAW" ~ '[^[:space:]]'::text)) |
| CK_EDUCATIONS_MAPPING_SOURCE | CHECK | CHECK (((("ORIGIN")::text <> 'MAPPING'::text) OR (("DOCUMENT_ID" IS NOT NULL) AND ("RESULT_ID" IS NOT NULL)))) |
| CK_EDUCATIONS_ORIGIN | CHECK | CHECK ((("ORIGIN")::text = ANY ((ARRAY['MAPPING'::character varying, 'USER'::character varying])::text[]))) |
| CK_EDUCATIONS_PERIOD | CHECK | CHECK (("START_DATE" <= "END_DATE")) |
| CK_EDUCATIONS_SCHOOL_OR_DEGREE | CHECK | CHECK ((("SCHOOL_RAW" IS NOT NULL) OR ("DEGREE_RAW" IS NOT NULL))) |
| CK_EDUCATIONS_SCHOOL_PAIR | CHECK | CHECK ((("SCHOOL_RAW" IS NULL) = ("SCHOOL_FOLDED" IS NULL))) |
| CK_EDUCATIONS_SCHOOL_RAW | CHECK | CHECK (("SCHOOL_RAW" ~ '[^[:space:]]'::text)) |
| CK_EDUCATIONS_START_PAIR | CHECK | CHECK ((("START_DATE" IS NULL) = ("START_PRECISION" IS NULL))) |
| CK_EDUCATIONS_START_PRECISION | CHECK | CHECK ((("START_PRECISION")::text = ANY ((ARRAY['YEAR'::character varying, 'MONTH'::character varying, 'DAY'::character varying])::text[]))) |
| CK_EDUCATIONS_STATE | CHECK | CHECK ((("STATE")::text = ANY ((ARRAY['UNVERIFIED'::character varying, 'CONFIRMED'::character varying, 'EDITED'::character varying])::text[]))) |
| FK_EDUCATIONS_DOCUMENT | FOREIGN KEY | FOREIGN KEY ("DOCUMENT_ID") REFERENCES "INGESTION"."DOCUMENTS"("ID") |
| FK_EDUCATIONS_RESULT | FOREIGN KEY | FOREIGN KEY ("RESULT_ID") REFERENCES "MAPPING"."RESULTS"("ID") |
| FK_EDUCATIONS_CANDIDATE | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."PROFILES"("CANDIDATE_ID") |
| PK_EDUCATIONS | PRIMARY KEY | PRIMARY KEY ("ID") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| PK_EDUCATIONS | CREATE UNIQUE INDEX "PK_EDUCATIONS" ON "CANDIDATE"."EDUCATIONS" USING btree ("ID") |
| IX_EDUCATIONS_CANDIDATE_DOCUMENT | CREATE INDEX "IX_EDUCATIONS_CANDIDATE_DOCUMENT" ON "CANDIDATE"."EDUCATIONS" USING btree ("CANDIDATE_ID", "DOCUMENT_ID") |

## Relations

```mermaid
erDiagram

"CANDIDATE.EDUCATIONS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.EDUCATIONS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EDUCATIONS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"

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
