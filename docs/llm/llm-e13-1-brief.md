# Brief E13.1 — Chỉnh tách chức danh, chỉ lấy việc làm, khoảng ngày mở = đang làm (llm-worker)

Bối cảnh (bench E13, 20 CV, chủ dự án chốt model GPT-6 Luna effort `low` ngày 29/11/2026):
recall vị trí tăng nhưng precision giảm vì prompt `whole-2-clean-xp-r3` tách chức danh quá tay và lấy cả hoạt động ngoài công việc.
Task này chỉ chỉnh prompt + hậu kiểm nhỏ, KHÔNG nới quy tắc "không bịa".

## Mục tiêu / acceptance
Cờ mới `CVC_LLM_PROMPT_RULES=v4` (giữ `v3` và mặc định cũ y nguyên, test sha256 prompt cũ vẫn xanh). `v4` = `v3` + 4 thay đổi, `PROMPT_VERSION` mới `whole-2-clean-xp-r4`:

1. **Quy tắc tách chức danh (thay C1 của v3)** — chỉ tách thành nhiều vị trí khi MỖI phần đứng một mình đã là một chức danh hoàn chỉnh (có danh từ vai trò: Manager, Director, Head, Lead, Officer, Accountant, Founder/Cofounder, Advisor, Consultant, Engineer, Specialist, Executive, CEO/COO/CFO…, Trưởng phòng, Giám đốc, Phó giám đốc, Kế toán trưởng, Chuyên viên, Nhân viên…).
   - Dấu nối được xét: `,` `|` `/` `&` `and` `kiêm` `cum` `(cum …)`.
   - Ví dụ TỰ BỊA (dùng nguyên các ví dụ này trong prompt, không dùng chuỗi từ CV thật):
     - "CTO & Co-founder" → 2 vị trí ("CTO", "Co-founder").
     - "Head of Logistics & Founder of ShopABC.vn" → 2.
     - "Trưởng phòng Kinh doanh kiêm Phó giám đốc chi nhánh" → 2.
     - "Sales Manager (cum Chief Accountant)" → 2.
     - "Plant cum Quality Manager" → 1 (phần "Plant" không phải chức danh).
     - "Head of Admin & HR" → 1; "Giám đốc Tài chính & Đầu tư" → 1 (nối hai lĩnh vực, không phải hai chức danh).
     - "Regional Director – Sales – Key Accounts" → 1.
   - Phần sau " – ", " - ", "|" mô tả phạm vi / kênh / ngành hàng / hình thức (ví dụ "Modern Trade Channel", "Kitchen Appliances Category", "Freelance", "Part-time") KHÔNG phải chức danh.
   - KHÔNG BAO GIỜ tạo chức danh chỉ gồm một từ chỉ lĩnh vực/bộ phận (ví dụ "Project", "Operations", "Sales", "Marketing", "Finance").
2. **Chỉ lấy việc làm** — chỉ đưa vào experiences các vị trí làm việc có công ty/tổ chức tuyển dụng, kể cả freelance/cố vấn/dự án tư vấn được CV liệt kê như một việc làm. KHÔNG lấy: chức vụ trong hội/hiệp hội/CLB nghề nghiệp, diễn giả/khách mời, giảng viên/trainer nội bộ là hoạt động phụ trong một việc làm khác, tình nguyện, giải thưởng.
3. **Khoảng ngày mở** — nhắc model: khoảng ngày kết thúc bằng dấu gạch không có ngày kết thúc (ví dụ "03.2021 -") nghĩa là đang làm: `end=null`, `ongoing=true`.
   Hậu kiểm code (chỉ khi `CVC_LLM_DATES=v3` và `PROMPT_RULES=v4`): nếu evidence kỳ hạn thỏa `has_open_period` + `_period_ends_source_line` hiện có, model trả `end=null` và `ongoing=false` → đặt `ongoing=true` và ghi issue `ONGOING_FROM_OPEN_RANGE` (chỉ mã, không nội dung). Không đổi trường hợp nào khác.
4. **Chặn mảnh chức danh** (hậu kiểm code, chỉ `v4`): bỏ vị trí có tiêu đề (sau chuẩn hóa lỏng) nằm trong danh sách cố định các từ lĩnh vực/bộ phận một từ (project, operations, sales, marketing, finance, accounting, hr, admin, business development, logistics, …) KHI cùng kinh nghiệm có vị trí khác cùng kỳ hạn; ghi issue `TITLE_FRAGMENT_DROPPED`. Không bỏ chức danh viết tắt hợp lệ (CEO, COO, CFO, CTO…).

## Không đổi
- Evidence luôn là chuỗi nguyên văn trong raw text theo offset code point; backend `MappingRemoteVerifier` không sửa.
- Không chạm backend, frontend, worker OCR; không thêm dependency.

## Mức / lý do
Mức 2 — chỉ đổi prompt + hậu kiểm sau cờ mới, không đổi schema hay hợp đồng với backend. Không cần dừng chờ duyệt plan; vẫn implementer → verifier → reviewer.

## Path
`llm-worker/src/cv_compass_llm/{prompts.py,validate.py,config.py,bench.py}`, `llm-worker/tests/**`, `llm-worker/README.md`, `llm-worker/.env.example`, `docs/llm/`.

## Test tối thiểu (dữ liệu tổng hợp tự viết)
- sha256 prompt v1/v2/v3 không đổi; v4 có hash mới.
- Các ví dụ tự bịa ở mục 1 nằm trong prompt v4; không có chuỗi nào trùng với tài liệu gold.
- Hậu kiểm 3: "03.2021 -" cuối dòng + ongoing=false → ongoing=true + issue; "03.2021 - 05.2022" không đổi; dấu gạch không ở cuối dòng không đổi; `v3` không đổi.
- Hậu kiểm 4: "Project" cùng kỳ hạn với vị trí khác → bị bỏ; "COO" đứng riêng → giữ; vị trí một từ duy nhất của kinh nghiệm → giữ.
- Bench allowlist chấp nhận `CVC_LLM_PROMPT_RULES=v4`.

## Check affected
llm-worker unittest (CPython 3.14.8, WSL Ubuntu-24.04) + `ruff check src tests` + `ruff format --check src tests`.
