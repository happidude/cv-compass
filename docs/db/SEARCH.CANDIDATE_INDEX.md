# SEARCH.CANDIDATE_INDEX

## Description

Bản chỉ mục tìm kiếm tổng hợp theo ứng viên.

## Columns

| Name | Type | Default | Nullable | Children | Parents | Comment |
| ---- | ---- | ------- | -------- | -------- | ------- | ------- |
| CANDIDATE_ID | bigint |  | false |  | [CANDIDATE.CANDIDATES](CANDIDATE.CANDIDATES.md) | Khóa chính chỉ mục và khóa ngoại tới ứng viên. |
| SEARCH_TEXT | text |  | false |  |  | Văn bản tìm kiếm đã bỏ dấu và chuyển chữ thường. |
| SEARCH_TSV | tsvector |  | false |  |  | Vector từ vựng phục vụ tìm kiếm toàn văn. |
| COMPANY_IDS | bigint[] | '{}'::bigint[] | false |  |  | Các công ty liên kết trực tiếp với kinh nghiệm ứng viên. |
| PARENT_COMPANY_IDS | bigint[] | '{}'::bigint[] | false |  |  | Các tập đoàn mẹ của công ty trong kinh nghiệm. |
| TITLE_IDS | bigint[] | '{}'::bigint[] | false |  |  | Các chức danh chuẩn hóa trong kinh nghiệm. |
| FUNCTION_CODES | text[] | '{}'::text[] | false |  |  | Các mã nhóm nghề phục vụ bộ lọc. |
| SENIORITY_CODES | text[] | '{}'::text[] | false |  |  | Các mã cấp bậc phục vụ bộ lọc. |
| INDUSTRY_CODES | text[] | '{}'::text[] | false |  |  | Các mã ngành phục vụ bộ lọc. |
| SCOPE_CODES | text[] | '{}'::text[] | false |  |  | Các mã phạm vi phục vụ bộ lọc. |
| LOCATION_PROVINCE | varchar(64) |  | true |  |  | Tên tỉnh thành chuẩn theo danh sách 63 tỉnh cũ. |
| TOTAL_EXPERIENCE_MONTHS | integer |  | true |  |  | Tổng số tháng kinh nghiệm đã tổng hợp. |
| HAS_AI_NORMALIZATION | boolean | false | false |  |  | Chỉ dấu ứng viên có dữ liệu chuẩn hóa do AI đề xuất. |
| UPDATED_AT | timestamp with time zone |  | false |  |  | Thời điểm cập nhật bản chỉ mục tìm kiếm. |
| PROVINCE_CODE | varchar(8) |  | true |  | [CATALOG.PROVINCES](CATALOG.PROVINCES.md) | Mã tỉnh thành hiệu lực; để trống khi chưa xác định. |
| BIRTH_YEAR | smallint |  | true |  |  | Năm sinh từ dữ liệu đã ghi nhận; để trống khi chưa xác định. |
| GENDER | varchar(6) |  | true |  |  | Giới tính MALE hoặc FEMALE; để trống khi chưa xác định. |
| LANGUAGE_CODES | text[] |  | true |  |  | Mảng mã ngôn ngữ; để trống khi không có dữ liệu ngôn ngữ. |
| NAME_FOLDED | text |  | true |  |  | Tên ứng viên bỏ dấu phục vụ tìm chính xác; để trống khi chưa có dữ liệu. |
| EMAIL_NORMALIZED | text |  | true |  |  | Email chuẩn hóa phục vụ tìm chính xác; để trống khi chưa có dữ liệu. |
| PHONE_NORMALIZED | text |  | true |  |  | Số điện thoại chuẩn hóa chỉ gồm chữ số; để trống khi chưa có dữ liệu. |
| LOCATION_PROVINCE_KEY | varchar(80) |  | true |  | [CATALOG.PROVINCE_NAMES](CATALOG.PROVINCE_NAMES.md) | Khóa tên tỉnh của địa chỉ hiện tại; để trống khi chưa xác định. |
| HOMETOWN_PROVINCE_KEY | varchar(80) |  | true |  | [CATALOG.PROVINCE_NAMES](CATALOG.PROVINCE_NAMES.md) | Khóa tên tỉnh của quê quán; để trống khi chưa xác định. |
| ABOUT_FOLDED | text |  | true |  |  | Giới thiệu và mục tiêu nghề nghiệp đã bỏ dấu để tìm theo chữ tự do; để trống khi cả hai đều rỗng. |

## Constraints

| Name | Type | Definition |
| ---- | ---- | ---------- |
| CK_CANDIDATE_INDEX_BIRTH_YEAR | CHECK | CHECK ((("BIRTH_YEAR" >= 1900) AND ("BIRTH_YEAR" <= 2100))) |
| CK_CANDIDATE_INDEX_GENDER | CHECK | CHECK ((("GENDER")::text = ANY ((ARRAY['MALE'::character varying, 'FEMALE'::character varying])::text[]))) |
| CK_CANDIDATE_INDEX_PHONE_NORMALIZED | CHECK | CHECK (("PHONE_NORMALIZED" ~ '^[0-9]+$'::text)) |
| CANDIDATE_INDEX_CANDIDATE_ID_fkey | FOREIGN KEY | FOREIGN KEY ("CANDIDATE_ID") REFERENCES "CANDIDATE"."CANDIDATES"("ID") ON DELETE CASCADE |
| CANDIDATE_INDEX_pkey | PRIMARY KEY | PRIMARY KEY ("CANDIDATE_ID") |
| FK_CANDIDATE_INDEX_PROVINCE | FOREIGN KEY | FOREIGN KEY ("PROVINCE_CODE") REFERENCES "CATALOG"."PROVINCES"("CODE") |
| FK_CANDIDATE_INDEX_HOMETOWN_PROVINCE_KEY | FOREIGN KEY | FOREIGN KEY ("HOMETOWN_PROVINCE_KEY") REFERENCES "CATALOG"."PROVINCE_NAMES"("NAME_FOLDED") |
| FK_CANDIDATE_INDEX_LOCATION_PROVINCE_KEY | FOREIGN KEY | FOREIGN KEY ("LOCATION_PROVINCE_KEY") REFERENCES "CATALOG"."PROVINCE_NAMES"("NAME_FOLDED") |

## Indexes

| Name | Definition |
| ---- | ---------- |
| CANDIDATE_INDEX_pkey | CREATE UNIQUE INDEX "CANDIDATE_INDEX_pkey" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("CANDIDATE_ID") |
| IDX_CANDIDATE_INDEX_SEARCH_TSV | CREATE INDEX "IDX_CANDIDATE_INDEX_SEARCH_TSV" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("SEARCH_TSV") |
| IDX_CANDIDATE_INDEX_SEARCH_TEXT | CREATE INDEX "IDX_CANDIDATE_INDEX_SEARCH_TEXT" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("SEARCH_TEXT" gin_trgm_ops) |
| IDX_CANDIDATE_INDEX_COMPANY_IDS | CREATE INDEX "IDX_CANDIDATE_INDEX_COMPANY_IDS" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("COMPANY_IDS") |
| IDX_CANDIDATE_INDEX_PARENT_COMPANY_IDS | CREATE INDEX "IDX_CANDIDATE_INDEX_PARENT_COMPANY_IDS" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("PARENT_COMPANY_IDS") |
| IDX_CANDIDATE_INDEX_TITLE_IDS | CREATE INDEX "IDX_CANDIDATE_INDEX_TITLE_IDS" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("TITLE_IDS") |
| IDX_CANDIDATE_INDEX_FUNCTION_CODES | CREATE INDEX "IDX_CANDIDATE_INDEX_FUNCTION_CODES" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("FUNCTION_CODES") |
| IDX_CANDIDATE_INDEX_SENIORITY_CODES | CREATE INDEX "IDX_CANDIDATE_INDEX_SENIORITY_CODES" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("SENIORITY_CODES") |
| IDX_CANDIDATE_INDEX_INDUSTRY_CODES | CREATE INDEX "IDX_CANDIDATE_INDEX_INDUSTRY_CODES" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("INDUSTRY_CODES") |
| IDX_CANDIDATE_INDEX_SCOPE_CODES | CREATE INDEX "IDX_CANDIDATE_INDEX_SCOPE_CODES" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("SCOPE_CODES") |
| IX_CANDIDATE_INDEX_PROVINCE_CODE | CREATE INDEX "IX_CANDIDATE_INDEX_PROVINCE_CODE" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("PROVINCE_CODE") |
| IX_CANDIDATE_INDEX_BIRTH_YEAR | CREATE INDEX "IX_CANDIDATE_INDEX_BIRTH_YEAR" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("BIRTH_YEAR") |
| IX_CANDIDATE_INDEX_GENDER | CREATE INDEX "IX_CANDIDATE_INDEX_GENDER" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("GENDER") |
| IX_CANDIDATE_INDEX_LANGUAGE_CODES | CREATE INDEX "IX_CANDIDATE_INDEX_LANGUAGE_CODES" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("LANGUAGE_CODES") |
| IX_CANDIDATE_INDEX_NAME_FOLDED | CREATE INDEX "IX_CANDIDATE_INDEX_NAME_FOLDED" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("NAME_FOLDED") |
| IX_CANDIDATE_INDEX_EMAIL_NORMALIZED | CREATE INDEX "IX_CANDIDATE_INDEX_EMAIL_NORMALIZED" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("EMAIL_NORMALIZED") |
| IX_CANDIDATE_INDEX_PHONE_NORMALIZED | CREATE INDEX "IX_CANDIDATE_INDEX_PHONE_NORMALIZED" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("PHONE_NORMALIZED") |
| IX_CANDIDATE_INDEX_LOCATION_PROVINCE_KEY | CREATE INDEX "IX_CANDIDATE_INDEX_LOCATION_PROVINCE_KEY" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("LOCATION_PROVINCE_KEY") |
| IX_CANDIDATE_INDEX_HOMETOWN_PROVINCE_KEY | CREATE INDEX "IX_CANDIDATE_INDEX_HOMETOWN_PROVINCE_KEY" ON "SEARCH"."CANDIDATE_INDEX" USING btree ("HOMETOWN_PROVINCE_KEY") |
| IX_CANDIDATE_INDEX_ABOUT_TRGM | CREATE INDEX "IX_CANDIDATE_INDEX_ABOUT_TRGM" ON "SEARCH"."CANDIDATE_INDEX" USING gin ("ABOUT_FOLDED" gin_trgm_ops) |

## Relations

```mermaid
erDiagram

"SEARCH.CANDIDATE_INDEX" |o--|| "CANDIDATE.CANDIDATES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;CANDIDATES#quot;(#quot;ID#quot;) ON DELETE CASCADE"
"SEARCH.CANDIDATE_INDEX" }o--o| "CATALOG.PROVINCES" : "FOREIGN KEY (#quot;PROVINCE_CODE#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCES#quot;(#quot;CODE#quot;)"
"SEARCH.CANDIDATE_INDEX" }o--o| "CATALOG.PROVINCE_NAMES" : "FOREIGN KEY (#quot;LOCATION_PROVINCE_KEY#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCE_NAMES#quot;(#quot;NAME_FOLDED#quot;)"
"SEARCH.CANDIDATE_INDEX" }o--o| "CATALOG.PROVINCE_NAMES" : "FOREIGN KEY (#quot;HOMETOWN_PROVINCE_KEY#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCE_NAMES#quot;(#quot;NAME_FOLDED#quot;)"

"SEARCH.CANDIDATE_INDEX" {
  bigint CANDIDATE_ID FK
  text SEARCH_TEXT
  tsvector SEARCH_TSV
  bigint__ COMPANY_IDS
  bigint__ PARENT_COMPANY_IDS
  bigint__ TITLE_IDS
  text__ FUNCTION_CODES
  text__ SENIORITY_CODES
  text__ INDUSTRY_CODES
  text__ SCOPE_CODES
  varchar_64_ LOCATION_PROVINCE
  integer TOTAL_EXPERIENCE_MONTHS
  boolean HAS_AI_NORMALIZATION
  timestamp_with_time_zone UPDATED_AT
  varchar_8_ PROVINCE_CODE FK
  smallint BIRTH_YEAR
  varchar_6_ GENDER
  text__ LANGUAGE_CODES
  text NAME_FOLDED
  text EMAIL_NORMALIZED
  text PHONE_NORMALIZED
  varchar_80_ LOCATION_PROVINCE_KEY FK
  varchar_80_ HOMETOWN_PROVINCE_KEY FK
  text ABOUT_FOLDED
}
"CANDIDATE.CANDIDATES" {
  bigint ID
  varchar_255_ FULL_NAME
  varchar_255_ EMAIL
  varchar_50_ PHONE
  varchar_255_ LOCATION
  text SUMMARY
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
}
"CATALOG.PROVINCES" {
  varchar_8_ CODE
  text NAME
  text NAME_FOLDED
  boolean ACTIVE
}
"CATALOG.PROVINCE_NAMES" {
  varchar_80_ NAME_FOLDED
  varchar_80_ NAME
  varchar_8_ STATUS
  varchar_8_ CURRENT_CODE FK
}
```

---

> Generated by [tbls](https://github.com/k1LoW/tbls)
