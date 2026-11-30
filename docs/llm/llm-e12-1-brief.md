# Brief E12.1 — Chỉnh prompt v3 (sản phẩm, kỹ năng, học vấn) + gọi lại khi mất ngày (llm-worker)

Bối cảnh: bench E12 ngày 30/11/2026 trên 20 CV, model GPT-6 Luna effort low.
- Kinh nghiệm tốt: công ty 0,94/0,99, chức danh 0,93/0,98.
- Trường mới yếu, do prompt hẹp:
  - sản phẩm 0,46/0,56: 8 CV trả 0 vì prompt chỉ lấy "named product";
  - kỹ năng 0,55/0,72: 5 CV trả 0 vì mục kỹ năng có tiêu đề khác "Skills";
  - học vấn: degree bị gộp kèm ngành.
- 1 CV mất ngày ở 7/9 vị trí (QUOTE_NOT_FOUND start, lỗi ngẫu nhiên của model).

Quyết định của chủ dự án (30/11): định nghĩa sản phẩm RỘNG; `degree` chỉ ghi bậc/tên bằng, ngành để ở `major`.

## Phạm vi
Sửa prompt `CVC_LLM_EXTRACTION=v3` tại chỗ (v3 chưa merge, chưa dùng thật), tăng `PROMPT_VERSION`. v1/v2/v4-không-v3 giữ nguyên byte-by-byte; test sha256 cũ vẫn xanh.

1. **Sản phẩm (định nghĩa mới)** — lấy mọi thứ ứng viên trực tiếp phụ trách hoặc làm ra, trong vai trò của chính họ (bán, marketing, sản xuất, phát triển, triển khai, quản lý):
   - thương hiệu;
   - dòng hoặc nhóm sản phẩm (ví dụ "máy lọc nước", "sơn công nghiệp", "phần mềm kế toán");
   - dự án, chương trình hoặc hệ thống có tên.

   KHÔNG lấy:
   - sản phẩm của công ty chỉ được nhắc trong đoạn giới thiệu công ty, khi vai trò ứng viên không làm trực tiếp với chúng (ví dụ nhân sự, kế toán);
   - sự kiện hoặc chương trình nội bộ cho nhân viên;
   - chủ đề đào tạo; nhà máy hoặc địa điểm; công cụ văn phòng chung chung.

   Cách ghi:
   - Danh sách nối bằng "/", ",", "&", "và", "and" → tách từng mục.
   - `name` là cụm ngắn nhất trong CV xác định được nó. Bỏ hậu tố chung chung (project, system, program, implementation, software, dự án, hệ thống) khi phần còn lại vẫn là cụm nguyên văn liền mạch trong quote.

   Ví dụ TỰ BỊA (chỉ dùng những ví dụ này):
   - "Managed sales of Lotus Grip / Lotus Cargo water filters for hotels" → 2 sản phẩm: "Lotus Grip", "Lotus Cargo".
   - "Led the Bluefin CRM rollout project" → "Bluefin CRM rollout".
   - "Responsible for term life and critical illness plans" → "term life", "critical illness plans".
   - "Fictional Corp is famous for Moonbix biscuits" kèm vai trò "HR Manager" → không có sản phẩm.
   - "Organized the year-end party for staff" → không có sản phẩm.
2. **Kỹ năng** — nhận mục kỹ năng theo mọi tiêu đề tương đương:
   - tiếng Anh: Skills, Key Skills, Core Skills, Core Expertise, Core Competencies, Competencies, Areas of Expertise, Technical Skills, Computer Skills, Soft Skills;
   - tiếng Việt: Kỹ năng, Kỹ năng mềm, Tin học, Năng lực.

   Vẫn KHÔNG khai thác kỹ năng từ mô tả công việc. Mục có câu dài thì mỗi gạch đầu dòng là 1 kỹ năng.
3. **Học vấn** — `degree` chỉ ghi bậc hoặc tên bằng (Bachelor, Cử nhân, Kỹ sư, Engineer, Thạc sĩ, Master, MBA, M.Sc., Associate's Degree, Cao đẳng…); ngành ghi vào `major`. Cả hai phải là substring nguyên văn của cùng một quote.
   Ví dụ tự bịa: "Bachelor of Lantern Engineering" → degree "Bachelor", major "Lantern Engineering".
4. **Gọi lại khi mất ngày** (áp dụng khi `PROMPT_RULES=v4`, cả v2 lẫn v3):
   - Điều kiện: một CV có ≥ 3 vị trí VÀ ≥ 50% số vị trí bị loại ngày bắt đầu do QUOTE_NOT_FOUND.
   - Khi đó gọi lại lời gọi kinh nghiệm đúng 1 lần, cùng model và cùng prompt.
   - Giữ kết quả có ít ngày bị loại hơn (hòa → giữ lần đầu).
   - Ghi issue `DATE_RETRY` (chỉ mã, không nội dung). Lifecycle/bench đếm thêm lời gọi.
   - Không lặp vô hạn. Không áp dụng cho personal.
5. **Metric `*.core` của bench** (`compare.py`):
   - `products.name.core`: bỏ phần trong ngoặc và các hậu tố chung chung như ở mục 1.
   - Thêm `extended.education.school.core`: chỉ so trường, theo tên lõi bỏ phần sau " – "/" - "/","/"(".
   - `education.core`: so trường lõi + bậc (degree) lõi; thiếu degree ở một bên thì chỉ so trường.

## Không đổi
- Evidence nguyên văn; validate như E12; không chạm backend, frontend, worker OCR; không thêm dependency.

## Mức
2 (prompt + metric + 1 lần gọi lại sau cờ đã có). Xếp chồng sau #115.

## Test (FakeProvider + dữ liệu tự bịa)
- Hash v1/v2/v4(không v3) không đổi; v3 có hash mới. Ví dụ trong prompt không trùng gold hay CV thật.
- Gọi lại:
  - 4/5 vị trí mất ngày → gọi lại 1 lần, giữ kết quả tốt hơn + `DATE_RETRY`;
  - 1/5 vị trí mất ngày → không gọi lại;
  - lần gọi lại tệ hơn → giữ lần đầu;
  - lần gọi lại lỗi provider → giữ lần đầu, không crash.
- Metric: hậu tố "project"/ngoặc được bỏ khi so core; education.school.core đúng trên dữ liệu tổng hợp.

## Check affected
llm-worker unittest (CPython 3.14.8, WSL) + `ruff check src tests` + `ruff format --check src tests`.

## Điều tra (không sửa code, chỉ báo cáo)
- Bench và dashboard OpenAI 30/11: ~100% token vào bị tính "ghi cache", 0 token "đọc cache", dù request v3 đã có `prompt_cache_key` và phần tĩnh khoảng 10–12k ký tự.
- Đọc tài liệu chính thức của OpenAI về prompt caching (không gọi API) và liệt kê các nguyên nhân có thể, ví dụ:
  - vị trí của schema `text.format` trong prefix;
  - `store:false`;
  - số request song song;
  - thời gian sống của cache;
  - ngưỡng tối thiểu.
- Đề xuất thí nghiệm nhỏ để chủ dự án tự chạy.
