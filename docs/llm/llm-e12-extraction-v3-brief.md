# Brief E12 (bản 2, 29/11/2026) — Trích xuất mở rộng v3: sản phẩm/khách hàng/domain, kỹ năng, học vấn, ngoại ngữ, chứng chỉ + bố cục prompt để dùng cache

Thay bản 28/11. Điểm mới so với bản cũ: model đã chốt (GPT-6 Luna effort `low`, Haiku 5.5 dự phòng); v3 xây trên quy tắc prompt `v4` của E13.1; metric dùng quy tắc "tên lõi" của E13; thêm bố cục prompt để tận dụng cache của provider; giới hạn token ra cho v3.

## Mục tiêu / acceptance
1. Cờ `CVC_LLM_EXTRACTION=v2|v3` (mặc định `v2` = hành vi hiện tại, test sha256 prompt cũ vẫn xanh). `v3` chỉ chạy cùng `CVC_LLM_PROMPT_RULES=v4` (thiếu → lỗi cấu hình có mã `EXTRACTION_V3_REQUIRES_RULES_V4`), kế thừa toàn bộ quy tắc chức danh/công ty/ngày của v4.
2. Schema v3: mỗi vị trí có `products[{name, client, domain}]`; cấp CV có `skills[]`, `education[{school, degree, major, start, end}]`, `languages[{language, level}]`, `certificates[{name, issuer, year}]`. Quy ước theo `gold-v3-spec.md`:
   - giữ chữ như CV; `skills` chỉ lấy từ mục Kỹ năng của CV;
   - `education` chỉ bằng chính quy; khóa ngắn hạn → `certificates`; điểm thi ngoại ngữ chỉ ở `languages`;
   - `domain` chọn 1 nhãn trong bảng domain v0 (trong gold-v3-spec), không khớp → `Khác: <nhãn ngắn>`; `domain` là nhãn phân loại nên không cần evidence nguyên văn, nhưng `name`/`client` phải có.
3. Không bịa: mọi giá trị nguyên văn mới (`name`, `client`, `skills`, `school`, `degree`, `major`, `language`, `level`, `certificates.*`) phải có evidence theo chế độ evidence hiện có và được validate local như trường cũ; không tìm thấy → loại + issue có mã (không chứa nội dung).
4. **Bố cục prompt cho cache:** phần tĩnh (hướng dẫn, ví dụ tự bịa, bảng domain, schema) đặt ĐẦU và giống hệt nhau giữa mọi CV; văn bản CV đặt CUỐI.
   - OpenAI: tự cache khi prefix ≥ 1024 token; thêm tham số `prompt_cache_key` cố định theo `PROMPT_VERSION`.
   - Anthropic: đánh dấu `cache_control` ở khối tĩnh. Kiểm tra ngưỡng tối thiểu theo tài liệu chính thức, chỉ đọc tài liệu, không gọi API.
   - Bench báo thêm `cached_input_tokens` / tỷ lệ cache theo cấu hình (đã có từ E13-D, đảm bảo v3 dùng được).
5. `CVC_LLM_MAX_OUTPUT_TOKENS` mặc định cho v3 = 6000 (v2 giữ 4000); bị cắt → issue `OUTPUT_TRUNCATED`, không retry vô hạn.
6. Gold/compare/bench:
   - `gold.py` đọc `experience-gold/3` (v2 vẫn đọc được).
   - Thêm metric precision/recall/F1 (chỉ in số tổng hợp), đều có bản `*.core` theo quy tắc tên lõi của E13:
     - `products.name` (khớp lỏng theo vị trí/công ty);
     - `products.client`;
     - `products.domain` (khớp chính xác nhãn);
     - `skills`;
     - `education` (school + degree);
     - `languages`;
     - `certificates.name`.
7. `pull` (gửi backend): với `v3` từ chối khởi động (`EXTRACTION_V3_NOT_SUPPORTED_BY_BACKEND`), vì backend/DB chưa có bảng cho trường mới (task sau).

## Ngoài phạm vi (task sau)
- **Backend:** bảng + `MappingRemoteVerifier` cho trường mới, với các ràng buộc:
  - evidence vẫn nguyên văn;
  - chuẩn hóa NFC khi lưu/tìm.
- **Search:** theo chức danh/công ty/sản phẩm có xếp hạng.
- **Batch API cho 100k CV:** khoảng 50% giá; cần luồng submit/poll/nhận kết quả.

## Mức / lý do
Mức 3 — đổi prompt/schema trích xuất dữ liệu cá nhân. Primary viết plan ngắn (slice/PR, ≤ ~400 dòng code/PR) rồi DỪNG chờ chủ dự án duyệt.

## Path
`llm-worker/src/cv_compass_llm/**`, `llm-worker/tests/**`, `llm-worker/README.md`, `llm-worker/.env.example`, `docs/llm/`. Loại trừ: backend, frontend, worker OCR, dependency.

## Ngữ cảnh đã biết
- Code liên quan:
  - `schema.py` (WHOLE_SCHEMA, EXPERIENCE_SCHEMA, PERSONAL_SCHEMA);
  - `prompts.py` (PROMPT_VERSION, rules v3/v4);
  - `validate.py`, `evidence.py`, `lines.py`, `dates.py`;
  - `gold.py` (`experience-gold/2`, load_gold);
  - `compare.py` (core metrics E13), `bench.py` (allowlist, usage tokens);
  - `providers/openai.py`, `providers/anthropic.py`.
- Anthropic giới hạn khoảng 16 trường anyOf/type-array trong schema strict; L7 đã có cơ chế bỏ từ khóa khi gửi. Schema v3 nhiều trường nullable hơn, cần kiểm tra lại giới hạn này.

## Test tối thiểu (FakeProvider + dữ liệu tổng hợp tự viết)
- v2 không đổi (sha256 prompt). v3 thiếu rules v4 → lỗi đúng mã.
- v3: trường mới hợp lệ được giữ; giá trị không có trong văn bản bị loại + issue; domain ngoài bảng → `Khác: …`.
- Prefix tĩnh của prompt v3 giống hệt nhau byte-by-byte giữa 2 CV khác nhau; CV nằm cuối.
- Request OpenAI có `prompt_cache_key`; request Anthropic có `cache_control` ở khối tĩnh. Kiểm tra bằng opener giả lập.
- Gold v3 load/so đúng, gold v2 vẫn chạy; metric và `*.core` trên dữ liệu tổng hợp; `pull` + v3 → lỗi đúng mã.

## Check affected
llm-worker unittest (CPython 3.14.8, WSL) + `ruff check src tests` + `ruff format --check src tests`.
