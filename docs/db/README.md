# CV Compass

## Tables

| Name | Columns | Comment | Type |
| ---- | ------- | ------- | ---- |
| [public.event_publication](public.event_publication.md) | 9 |  | BASE TABLE |
| [INGESTION.IMPORT_BATCHES](INGESTION.IMPORT_BATCHES.md) | 7 | Đợt nhập CV cùng số lượng và trạng thái tổng hợp. | BASE TABLE |
| [CANDIDATE.CANDIDATES](CANDIDATE.CANDIDATES.md) | 8 | Định danh ứng viên và thông tin cơ bản ban đầu. | BASE TABLE |
| [INGESTION.DOCUMENTS](INGESTION.DOCUMENTS.md) | 10 | Tài liệu CV gốc cùng thông tin lưu trữ và trạng thái xử lý. | BASE TABLE |
| [INGESTION.PROCESSING_JOBS](INGESTION.PROCESSING_JOBS.md) | 17 | Công việc xử lý tài liệu cùng trạng thái và lịch thử lại OCR. | BASE TABLE |
| [INGESTION.EXTRACTIONS](INGESTION.EXTRACTIONS.md) | 12 | Kết quả trích xuất văn bản và OCR được giữ nguyên từ tài liệu. | BASE TABLE |
| [INGESTION.IMPORT_ITEMS](INGESTION.IMPORT_ITEMS.md) | 7 | Kết quả nhập từng tệp trong một đợt nhập CV. | BASE TABLE |
| [INGESTION.DISK_OBSERVATIONS](INGESTION.DISK_OBSERVATIONS.md) | 11 | Thông tin quan sát tệp để xác định độ ổn định trước khi nhập. | BASE TABLE |
| [INGESTION.DISK_IMPORT_FILES](INGESTION.DISK_IMPORT_FILES.md) | 20 | Lịch sử nhập tệp từ thư mục và trạng thái di chuyển tệp. | BASE TABLE |
| [INGESTION.OCR_ATTEMPTS](INGESTION.OCR_ATTEMPTS.md) | 18 | Lần thực hiện OCR cùng thời hạn thuê và kết quả kết thúc. | BASE TABLE |
| [MAPPING.CONFIGS](MAPPING.CONFIGS.md) | 7 | Phiên bản cấu hình ánh xạ và trạng thái kiểm định. | BASE TABLE |
| [MAPPING.SETTINGS](MAPPING.SETTINGS.md) | 4 | Cấu hình ánh xạ đang hoạt động và con trỏ quét bền vững. | BASE TABLE |
| [MAPPING.JOBS](MAPPING.JOBS.md) | 17 | Công việc ánh xạ kết quả trích xuất theo cấu hình và phiên bản bộ máy. | BASE TABLE |
| [MAPPING.RESULTS](MAPPING.RESULTS.md) | 7 | Kết quả ánh xạ bất biến cùng phiên bản cấu trúc và chất lượng. | BASE TABLE |
| [CANDIDATE.PROFILES](CANDIDATE.PROFILES.md) | 21 | Hồ sơ ứng viên có phiên bản và trạng thái xác nhận thông tin. | BASE TABLE |
| [CANDIDATE.EXPERIENCES](CANDIDATE.EXPERIENCES.md) | 27 | Kinh nghiệm ứng viên cùng nguồn bằng chứng và trạng thái xác nhận. | BASE TABLE |
| [CANDIDATE.PUBLICATIONS](CANDIDATE.PUBLICATIONS.md) | 8 | Sổ công bố kết quả ánh xạ vào hồ sơ ứng viên. | BASE TABLE |
| [CANDIDATE.PROPOSALS](CANDIDATE.PROPOSALS.md) | 9 | Đề xuất cập nhật hồ sơ từ kết quả ánh xạ và quyết định xử lý. | BASE TABLE |
| [CANDIDATE.HISTORY](CANDIDATE.HISTORY.md) | 8 | Lịch sử thay đổi hồ sơ ứng viên theo phiên bản. | BASE TABLE |
| [CANDIDATE.PUBLICATION_SETTINGS](CANDIDATE.PUBLICATION_SETTINGS.md) | 3 | Con trỏ quét bền vững phục vụ công bố hồ sơ. | BASE TABLE |
| [IDENTITY.USERS](IDENTITY.USERS.md) | 4 | Tài khoản người dùng cùng vai trò và trạng thái hoạt động. | BASE TABLE |
| [MAPPING.ATTEMPTS](MAPPING.ATTEMPTS.md) | 19 | Lần thực hiện ánh xạ từ xa cùng thời hạn thuê và kết quả kết thúc. | BASE TABLE |
| [CATALOG.TAXONOMY_CODES](CATALOG.TAXONOMY_CODES.md) | 5 | Bảng mã phân loại theo phiên bản đã duyệt. | BASE TABLE |
| [CATALOG.ENTRIES](CATALOG.ENTRIES.md) | 14 | Danh mục công ty và chức danh chuẩn hóa theo loại. | BASE TABLE |
| [CATALOG.ALIASES](CATALOG.ALIASES.md) | 15 | Ánh xạ cách viết bí danh tới mục danh mục và hàng đợi chuẩn hóa; ENTRY_ID để trống khi bí danh đang chờ chuẩn hóa. | BASE TABLE |
| [SEARCH.CANDIDATE_INDEX](SEARCH.CANDIDATE_INDEX.md) | 24 | Bản chỉ mục tìm kiếm tổng hợp theo ứng viên. | BASE TABLE |
| [MAPPING.REMAP_RUNS](MAPPING.REMAP_RUNS.md) | 14 | Lượt chạy lại mapping theo phạm vi và cấu hình được chốt khi tạo. | BASE TABLE |
| [CANDIDATE.EXPERIENCE_PRODUCTS](CANDIDATE.EXPERIENCE_PRODUCTS.md) | 18 | Sản phẩm gắn với từng vị trí kinh nghiệm của ứng viên. | BASE TABLE |
| [CANDIDATE.SKILLS](CANDIDATE.SKILLS.md) | 12 | Kỹ năng của ứng viên theo từng tài liệu nguồn. | BASE TABLE |
| [CANDIDATE.EDUCATIONS](CANDIDATE.EDUCATIONS.md) | 20 | Học vấn của ứng viên, giữ nguyên văn và độ chính xác ngày. | BASE TABLE |
| [CANDIDATE.LANGUAGES](CANDIDATE.LANGUAGES.md) | 15 | Ngoại ngữ của ứng viên theo từng tài liệu nguồn. | BASE TABLE |
| [CANDIDATE.CERTIFICATES](CANDIDATE.CERTIFICATES.md) | 14 | Chứng chỉ của ứng viên theo từng tài liệu nguồn. | BASE TABLE |
| [CATALOG.PROVINCES](CATALOG.PROVINCES.md) | 4 | Danh mục tỉnh thành hiệu lực phục vụ bộ lọc tìm kiếm. | BASE TABLE |
| [CATALOG.PROVINCE_ALIASES](CATALOG.PROVINCE_ALIASES.md) | 4 | Tên chuẩn, tên cũ và bí danh quy đổi về tỉnh thành hiệu lực. | BASE TABLE |
| [SEARCH.EXPERIENCE_INDEX](SEARCH.EXPERIENCE_INDEX.md) | 6 | Chỉ mục chữ và nhóm kinh nghiệm được dựng lại theo ứng viên. | BASE TABLE |
| [SEARCH.SUGGESTIONS](SEARCH.SUGGESTIONS.md) | 9 | Gợi ý tìm kiếm tính sẵn theo chức danh, công ty, sản phẩm hoặc lĩnh vực. | BASE TABLE |
| [CANDIDATE.REFERENCES](CANDIDATE.REFERENCES.md) | 20 | Người tham chiếu ghi trong CV của ứng viên, theo từng tài liệu nguồn. | BASE TABLE |
| [CANDIDATE.ACHIEVEMENTS](CANDIDATE.ACHIEVEMENTS.md) | 15 | Thành tích và khóa đào tạo ghi trong CV của ứng viên, theo từng tài liệu nguồn. | BASE TABLE |
| [CANDIDATE.SALARIES](CANDIDATE.SALARIES.md) | 18 | Mức lương hiện tại hoặc mong muốn ghi trong CV của ứng viên, theo từng tài liệu nguồn. | BASE TABLE |
| [CANDIDATE.LINKS](CANDIDATE.LINKS.md) | 14 | Liên kết ghi trong CV của ứng viên (chữ hoặc annotation), theo từng tài liệu nguồn. | BASE TABLE |
| [CATALOG.PROVINCE_NAMES](CATALOG.PROVINCE_NAMES.md) | 4 | Tên tỉnh thành đúng như CV ghi (hiện hành và trước sáp nhập) dùng cho bộ lọc tìm kiếm. | BASE TABLE |

## Stored procedures and functions

| Name | ReturnType | Arguments | Type |
| ---- | ------- | ------- | ---- |
| public.protect_mapping_config | trigger |  | FUNCTION |
| public.protect_mapping_result | trigger |  | FUNCTION |
| public.unaccent | text | regdictionary, text | FUNCTION |
| public.unaccent | text | text | FUNCTION |
| public.unaccent_init | internal | internal | FUNCTION |
| public.unaccent_lexize | internal | internal, internal, internal, internal | FUNCTION |
| public.set_limit | float4 | real | FUNCTION |
| public.show_limit | float4 |  | FUNCTION |
| public.show_trgm | _text | text | FUNCTION |
| public.similarity | float4 | text, text | FUNCTION |
| public.similarity_op | bool | text, text | FUNCTION |
| public.word_similarity | float4 | text, text | FUNCTION |
| public.word_similarity_op | bool | text, text | FUNCTION |
| public.word_similarity_commutator_op | bool | text, text | FUNCTION |
| public.similarity_dist | float4 | text, text | FUNCTION |
| public.word_similarity_dist_op | float4 | text, text | FUNCTION |
| public.word_similarity_dist_commutator_op | float4 | text, text | FUNCTION |
| public.gtrgm_in | gtrgm | cstring | FUNCTION |
| public.gtrgm_out | cstring | gtrgm | FUNCTION |
| public.gtrgm_consistent | bool | internal, text, smallint, oid, internal | FUNCTION |
| public.gtrgm_distance | float8 | internal, text, smallint, oid, internal | FUNCTION |
| public.gtrgm_compress | internal | internal | FUNCTION |
| public.gtrgm_decompress | internal | internal | FUNCTION |
| public.gtrgm_penalty | internal | internal, internal, internal | FUNCTION |
| public.gtrgm_picksplit | internal | internal, internal | FUNCTION |
| public.gtrgm_union | gtrgm | internal, internal | FUNCTION |
| public.gtrgm_same | internal | gtrgm, gtrgm, internal | FUNCTION |
| public.gin_extract_value_trgm | internal | text, internal | FUNCTION |
| public.gin_extract_query_trgm | internal | text, internal, smallint, internal, internal, internal, internal | FUNCTION |
| public.gin_trgm_consistent | bool | internal, smallint, text, integer, internal, internal, internal, internal | FUNCTION |
| public.gin_trgm_triconsistent | char | internal, smallint, text, integer, internal, internal, internal | FUNCTION |
| public.strict_word_similarity | float4 | text, text | FUNCTION |
| public.strict_word_similarity_op | bool | text, text | FUNCTION |
| public.strict_word_similarity_commutator_op | bool | text, text | FUNCTION |
| public.strict_word_similarity_dist_op | float4 | text, text | FUNCTION |
| public.strict_word_similarity_dist_commutator_op | float4 | text, text | FUNCTION |
| public.gtrgm_options | void | internal | FUNCTION |

## Relations

```mermaid
erDiagram

"INGESTION.DOCUMENTS" }o--o| "INGESTION.IMPORT_BATCHES" : "FOREIGN KEY (#quot;BATCH_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;IMPORT_BATCHES#quot;(#quot;ID#quot;)"
"INGESTION.DOCUMENTS" }o--o| "CANDIDATE.CANDIDATES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;CANDIDATES#quot;(#quot;ID#quot;)"
"INGESTION.PROCESSING_JOBS" }o--|| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;CV_DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"INGESTION.PROCESSING_JOBS" }o--|| "INGESTION.OCR_ATTEMPTS" : "FOREIGN KEY (#quot;CURRENT_ATTEMPT_ID#quot;, #quot;ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;OCR_ATTEMPTS#quot;(#quot;ID#quot;, #quot;JOB_ID#quot;)"
"INGESTION.EXTRACTIONS" }o--|| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;CV_DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"INGESTION.EXTRACTIONS" }o--|| "INGESTION.PROCESSING_JOBS" : "FOREIGN KEY (#quot;PROCESSING_JOB_ID#quot;, #quot;CV_DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;PROCESSING_JOBS#quot;(#quot;ID#quot;, #quot;CV_DOCUMENT_ID#quot;)"
"INGESTION.EXTRACTIONS" }o--|| "INGESTION.OCR_ATTEMPTS" : "FOREIGN KEY (#quot;ATTEMPT_ID#quot;, #quot;PROCESSING_JOB_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;OCR_ATTEMPTS#quot;(#quot;ID#quot;, #quot;JOB_ID#quot;)"
"INGESTION.IMPORT_ITEMS" }o--|| "INGESTION.IMPORT_BATCHES" : "FOREIGN KEY (#quot;BATCH_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;IMPORT_BATCHES#quot;(#quot;ID#quot;)"
"INGESTION.IMPORT_ITEMS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"INGESTION.DISK_IMPORT_FILES" }o--o| "INGESTION.IMPORT_BATCHES" : "FOREIGN KEY (#quot;BATCH_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;IMPORT_BATCHES#quot;(#quot;ID#quot;)"
"INGESTION.DISK_IMPORT_FILES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"INGESTION.OCR_ATTEMPTS" }o--|| "INGESTION.PROCESSING_JOBS" : "FOREIGN KEY (#quot;JOB_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;PROCESSING_JOBS#quot;(#quot;ID#quot;)"
"MAPPING.SETTINGS" }o--o| "MAPPING.CONFIGS" : "FOREIGN KEY (#quot;ACTIVE_CONFIG_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;CONFIGS#quot;(#quot;ID#quot;)"
"MAPPING.JOBS" }o--|| "INGESTION.EXTRACTIONS" : "FOREIGN KEY (#quot;EXTRACTION_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;EXTRACTIONS#quot;(#quot;ID#quot;)"
"MAPPING.JOBS" }o--|| "MAPPING.CONFIGS" : "FOREIGN KEY (#quot;CONFIG_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;CONFIGS#quot;(#quot;ID#quot;)"
"MAPPING.JOBS" }o--o| "MAPPING.REMAP_RUNS" : "FOREIGN KEY (#quot;REMAP_RUN_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;REMAP_RUNS#quot;(#quot;ID#quot;)"
"MAPPING.RESULTS" |o--|| "MAPPING.JOBS" : "FOREIGN KEY (#quot;JOB_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;JOBS#quot;(#quot;ID#quot;)"
"CANDIDATE.PROFILES" |o--|| "CANDIDATE.CANDIDATES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;CANDIDATES#quot;(#quot;ID#quot;)"
"CANDIDATE.PROFILES" }o--o| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;CURRENT_COMPANY_ID#quot;, #quot;CURRENT_COMPANY_KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;)"
"CANDIDATE.PROFILES" }o--o| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;CURRENT_TITLE_ID#quot;, #quot;CURRENT_TITLE_KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;)"
"CANDIDATE.EXPERIENCES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.EXPERIENCES" }o--o| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;COMPANY_ID#quot;, #quot;COMPANY_KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;)"
"CANDIDATE.EXPERIENCES" }o--o| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;TITLE_ID#quot;, #quot;TITLE_KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;)"
"CANDIDATE.PUBLICATIONS" }o--|| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.PUBLICATIONS" |o--|| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.PUBLICATIONS" }o--o| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.PROPOSALS" }o--|| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.PROPOSALS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.PROPOSALS" }o--|| "CANDIDATE.PUBLICATIONS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PUBLICATIONS#quot;(#quot;RESULT_ID#quot;)"
"CANDIDATE.HISTORY" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"MAPPING.ATTEMPTS" }o--|| "MAPPING.JOBS" : "FOREIGN KEY (#quot;JOB_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;JOBS#quot;(#quot;ID#quot;)"
"CATALOG.ENTRIES" }o--o| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;PARENT_ID#quot;, #quot;PARENT_KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;)"
"CATALOG.ALIASES" }o--|| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;ENTRY_ID#quot;, #quot;KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;) ON DELETE CASCADE"
"SEARCH.CANDIDATE_INDEX" |o--|| "CANDIDATE.CANDIDATES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;CANDIDATES#quot;(#quot;ID#quot;) ON DELETE CASCADE"
"SEARCH.CANDIDATE_INDEX" }o--o| "CATALOG.PROVINCES" : "FOREIGN KEY (#quot;PROVINCE_CODE#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCES#quot;(#quot;CODE#quot;)"
"SEARCH.CANDIDATE_INDEX" }o--o| "CATALOG.PROVINCE_NAMES" : "FOREIGN KEY (#quot;HOMETOWN_PROVINCE_KEY#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCE_NAMES#quot;(#quot;NAME_FOLDED#quot;)"
"SEARCH.CANDIDATE_INDEX" }o--o| "CATALOG.PROVINCE_NAMES" : "FOREIGN KEY (#quot;LOCATION_PROVINCE_KEY#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCE_NAMES#quot;(#quot;NAME_FOLDED#quot;)"
"MAPPING.REMAP_RUNS" }o--|| "MAPPING.CONFIGS" : "FOREIGN KEY (#quot;CONFIG_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;CONFIGS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--|| "CANDIDATE.EXPERIENCES" : "FOREIGN KEY (#quot;EXPERIENCE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;EXPERIENCES#quot;(#quot;ID#quot;)"
"CANDIDATE.EXPERIENCE_PRODUCTS" }o--o| "CATALOG.TAXONOMY_CODES" : "FOREIGN KEY (#quot;DOMAIN_KIND#quot;, #quot;DOMAIN_CODE#quot;) REFERENCES #quot;CATALOG#quot;.#quot;TAXONOMY_CODES#quot;(#quot;KIND#quot;, #quot;CODE#quot;)"
"CANDIDATE.SKILLS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SKILLS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SKILLS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.EDUCATIONS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EDUCATIONS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.EDUCATIONS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.LANGUAGES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LANGUAGES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LANGUAGES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.CERTIFICATES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.CERTIFICATES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.CERTIFICATES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CATALOG.PROVINCE_ALIASES" }o--|| "CATALOG.PROVINCES" : "FOREIGN KEY (#quot;PROVINCE_CODE#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCES#quot;(#quot;CODE#quot;)"
"SEARCH.EXPERIENCE_INDEX" }o--|| "CANDIDATE.CANDIDATES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;CANDIDATES#quot;(#quot;ID#quot;) ON DELETE CASCADE"
"SEARCH.SUGGESTIONS" }o--|| "CATALOG.ENTRIES" : "FOREIGN KEY (#quot;ENTRY_ID#quot;, #quot;KIND#quot;) REFERENCES #quot;CATALOG#quot;.#quot;ENTRIES#quot;(#quot;ID#quot;, #quot;KIND#quot;) ON DELETE CASCADE"
"CANDIDATE.REFERENCES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.REFERENCES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.REFERENCES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.ACHIEVEMENTS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.ACHIEVEMENTS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.ACHIEVEMENTS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.SALARIES" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SALARIES" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.SALARIES" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CANDIDATE.LINKS" }o--o| "INGESTION.DOCUMENTS" : "FOREIGN KEY (#quot;DOCUMENT_ID#quot;) REFERENCES #quot;INGESTION#quot;.#quot;DOCUMENTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LINKS" }o--o| "MAPPING.RESULTS" : "FOREIGN KEY (#quot;RESULT_ID#quot;) REFERENCES #quot;MAPPING#quot;.#quot;RESULTS#quot;(#quot;ID#quot;)"
"CANDIDATE.LINKS" }o--|| "CANDIDATE.PROFILES" : "FOREIGN KEY (#quot;CANDIDATE_ID#quot;) REFERENCES #quot;CANDIDATE#quot;.#quot;PROFILES#quot;(#quot;CANDIDATE_ID#quot;)"
"CATALOG.PROVINCE_NAMES" }o--o| "CATALOG.PROVINCES" : "FOREIGN KEY (#quot;CURRENT_CODE#quot;) REFERENCES #quot;CATALOG#quot;.#quot;PROVINCES#quot;(#quot;CODE#quot;)"

"public.event_publication" {
  uuid id
  timestamp_with_time_zone publication_date
  varchar_255_ listener_id
  text serialized_event
  varchar_255_ event_type
  timestamp_with_time_zone completion_date
  timestamp_with_time_zone last_resubmission_date
  integer completion_attempts
  varchar_255_ status
}
"INGESTION.IMPORT_BATCHES" {
  bigint ID
  integer TOTAL_FILES
  integer SUCCESS_COUNT
  integer FAILED_COUNT
  varchar_20_ STATUS
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone COMPLETED_AT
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
"INGESTION.PROCESSING_JOBS" {
  bigint ID FK
  bigint CV_DOCUMENT_ID FK
  varchar_20_ STATUS
  integer RETRY_COUNT
  text ERROR_MESSAGE
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone STARTED_AT
  timestamp_with_time_zone COMPLETED_AT
  varchar_128_ PROFILE_REVISION
  integer GENERATION
  integer MAX_ATTEMPTS
  integer ATTEMPTS_STARTED
  timestamp_with_time_zone NEXT_ATTEMPT_AT
  bigint CURRENT_ATTEMPT_ID FK
  jsonb ADMISSION_SNAPSHOT
  varchar_40_ END_REASON
  varchar_60_ ERROR_CODE
}
"INGESTION.EXTRACTIONS" {
  bigint ID
  bigint CV_DOCUMENT_ID FK
  bigint PROCESSING_JOB_ID FK
  text RAW_TEXT
  jsonb STRUCTURED_DATA
  varchar_30_ EXTRACTION_METHOD
  timestamp_with_time_zone CREATED_AT
  bigint ATTEMPT_ID FK
  jsonb OCR_RESULT
  varchar_20_ OCR_STATUS
  varchar_128_ PROFILE_REVISION
  jsonb PROVENANCE
}
"INGESTION.IMPORT_ITEMS" {
  bigint ID
  timestamp_with_time_zone CREATED_AT
  bigint BATCH_ID FK
  integer FILE_ORDER
  varchar_255_ DISPLAY_NAME
  bigint DOCUMENT_ID FK
  varchar_40_ ERROR_CODE
}
"INGESTION.DISK_OBSERVATIONS" {
  bigint ID
  character_64_ SOURCE_KEY
  text FILE_NAME
  bigint SIZE_BYTES
  varchar_40_ MODIFIED
  text FILE_KEY
  timestamp_with_time_zone OBSERVED_SINCE
  uuid LAST_SCAN
  integer READ_ATTEMPTS
  timestamp_with_time_zone NEXT_READ_AT
  varchar_40_ ERROR_CODE
}
"INGESTION.DISK_IMPORT_FILES" {
  bigint ID
  character_64_ SOURCE_KEY
  text FILE_NAME
  character_64_ SHA256
  bigint SIZE_BYTES
  varchar_40_ MODIFIED
  text FILE_KEY
  varchar_30_ STATE
  integer ATTEMPTS
  integer READ_FAILURES_APPLIED
  integer MOVE_ATTEMPTS
  timestamp_with_time_zone NEXT_ATTEMPT_AT
  timestamp_with_time_zone NEXT_MOVE_AT
  bigint BATCH_ID FK
  bigint DOCUMENT_ID FK
  varchar_40_ ERROR_CODE
  varchar_40_ MOVE_ERROR_CODE
  varchar_36_ TARGET_NAME
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
}
"INGESTION.OCR_ATTEMPTS" {
  bigint ID
  timestamp_with_time_zone CREATED_AT
  uuid PUBLIC_ID
  bigint JOB_ID FK
  integer ATTEMPT_NO
  varchar_128_ WORKER_ID
  uuid CLAIM_REQUEST_ID
  character_64_ CLAIM_BODY_SHA256
  character_64_ LEASE_TOKEN_HASH
  timestamp_with_time_zone LEASE_EXPIRES_AT
  timestamp_with_time_zone HARD_DEADLINE_AT
  timestamp_with_time_zone RECLAIM_AFTER
  varchar_20_ STATUS
  timestamp_with_time_zone STARTED_AT
  timestamp_with_time_zone FINISHED_AT
  varchar_40_ END_REASON
  varchar_60_ ERROR_CODE
  character_64_ OUTCOME_SHA256
}
"MAPPING.CONFIGS" {
  bigint ID
  varchar_128_ REVISION
  jsonb DEFINITION
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone ACTIVATED_AT
  character_64_ CONTENT_SHA256
  varchar_10_ VALIDATION_STATE
}
"MAPPING.SETTINGS" {
  bigint ID
  bigint ACTIVE_CONFIG_ID FK
  bigint SCAN_AFTER_ID
  bigint SCAN_UPPER_ID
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
"MAPPING.RESULTS" {
  bigint ID
  bigint JOB_ID FK
  integer SCHEMA_VERSION
  varchar_24_ QUALITY
  character_64_ DIGEST
  jsonb RESULT
  timestamp_with_time_zone CREATED_AT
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
"CANDIDATE.PROPOSALS" {
  uuid ID
  bigint CANDIDATE_ID FK
  bigint RESULT_ID FK
  bigint DOCUMENT_ID FK
  jsonb DATA
  varchar_10_ STATUS
  varchar_100_ DECIDED_BY
  timestamp_with_time_zone DECIDED_AT
  varchar_20_ KIND
}
"CANDIDATE.HISTORY" {
  bigint ID
  bigint CANDIDATE_ID FK
  bigint VERSION
  varchar_100_ ACTOR
  varchar_40_ ACTION
  jsonb BEFORE
  jsonb AFTER
  timestamp_with_time_zone CREATED_AT
}
"CANDIDATE.PUBLICATION_SETTINGS" {
  integer ID
  bigint AFTER_ID
  bigint UPPER_ID
}
"IDENTITY.USERS" {
  varchar_100_ USERNAME
  varchar_100_ PASSWORD_HASH
  varchar_5_ ROLE
  boolean ENABLED
}
"MAPPING.ATTEMPTS" {
  bigint ID
  uuid PUBLIC_ID
  bigint JOB_ID FK
  integer ATTEMPT_NO
  varchar_128_ WORKER_ID
  uuid CLAIM_REQUEST_ID
  character_64_ CLAIM_BODY_SHA256
  character_64_ LEASE_TOKEN_HASH
  timestamp_with_time_zone LEASE_EXPIRES_AT
  timestamp_with_time_zone HARD_DEADLINE_AT
  timestamp_with_time_zone RECLAIM_AFTER
  varchar_20_ STATUS
  timestamp_with_time_zone STARTED_AT
  timestamp_with_time_zone FINISHED_AT
  varchar_40_ END_REASON
  varchar_60_ ERROR_CODE
  character_64_ OUTCOME_SHA256
  jsonb PROVENANCE
  timestamp_with_time_zone CREATED_AT
}
"CATALOG.TAXONOMY_CODES" {
  varchar_16_ KIND
  varchar_64_ CODE
  text LABEL_VI
  varchar_32_ TAXONOMY_VERSION
  boolean ACTIVE
}
"CATALOG.ENTRIES" {
  bigint ID
  varchar_8_ KIND
  text NAME
  text NAME_FOLDED
  bigint PARENT_ID FK
  varchar_8_ PARENT_KIND FK
  varchar_64_ INDUSTRY_CODE
  text__ FUNCTION_CODES
  varchar_64_ SENIORITY_CODE
  varchar_64_ SCOPE_CODE
  text PROPOSED_LABEL
  varchar_8_ ORIGIN
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
}
"CATALOG.ALIASES" {
  bigint ID
  varchar_8_ KIND FK
  text ALIAS_FOLDED
  bigint ENTRY_ID FK
  text ALIAS_RAW
  varchar_8_ ORIGIN
  text CONTEXT_COMPANY
  varchar_16_ STATE
  integer ATTEMPTS
  integer MAX_ATTEMPTS
  uuid TOKEN
  timestamp_with_time_zone LEASE_EXPIRES_AT
  timestamp_with_time_zone NEXT_ATTEMPT_AT
  varchar_40_ ERROR_CODE
  timestamp_with_time_zone COMPLETED_AT
}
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
"MAPPING.REMAP_RUNS" {
  bigint ID
  varchar_16_ SCOPE_KIND
  jsonb SCOPE_VALUE
  bigint CONFIG_ID FK
  varchar_16_ STATE
  bigint CURSOR_EXTRACTION_ID
  bigint UPPER_EXTRACTION_ID
  bigint SELECTED
  bigint QUEUED
  bigint SKIPPED
  varchar_128_ CREATED_BY
  timestamp_with_time_zone CREATED_AT
  timestamp_with_time_zone UPDATED_AT
  timestamp_with_time_zone FINISHED_AT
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
"CATALOG.PROVINCES" {
  varchar_8_ CODE
  text NAME
  text NAME_FOLDED
  boolean ACTIVE
}
"CATALOG.PROVINCE_ALIASES" {
  text ALIAS_FOLDED
  varchar_8_ PROVINCE_CODE FK
  text ALIAS_NAME
  varchar_8_ KIND
}
"SEARCH.EXPERIENCE_INDEX" {
  uuid EXPERIENCE_ID
  bigint CANDIDATE_ID FK
  uuid GROUP_ID
  text TITLE_FOLDED
  text COMPANY_FOLDED
  timestamp_with_time_zone UPDATED_AT
}
"SEARCH.SUGGESTIONS" {
  bigint ID
  varchar_8_ KIND FK
  bigint ENTRY_ID FK
  varchar_64_ CODE
  text LABEL
  text TEXT_FOLDED
  text PARENT_NAME
  integer CANDIDATE_COUNT
  timestamp_with_time_zone UPDATED_AT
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
"CATALOG.PROVINCE_NAMES" {
  varchar_80_ NAME_FOLDED
  varchar_80_ NAME
  varchar_8_ STATUS
  varchar_8_ CURRENT_CODE FK
}
```

---

> Generated by [tbls](https://github.com/k1LoW/tbls)
