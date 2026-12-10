# Brief phase TF — Trường theo Template client + Search (LLM + backend + UI)

Ngày: 10/12/2026. Base: `develop` @ bbd6f55 (Search v2 #127–#134 đã merge; P-V3 A→D1 #118–#122 đã merge).
Mức 3 — đổi prompt/schema LLM, hợp đồng worker↔backend (cả OCR), migration, dữ liệu cá nhân (cả người thứ ba), search/ranking.
**Primary (Claude Code) đọc code một lần, viết plan `docs/specs/tf-plan.md` rồi DỪNG chờ chủ dự án duyệt.**
Implement do Claude subagent (`.claude/agents/implementer`) — KHÔNG dùng Codex (`codex-task.ps1`) cho phase này.

## Nguồn yêu cầu (chủ dự án, 10/12/2026 — đã chốt)
Template client (Excel) chia nhóm theo màu, thứ tự cột A→W:
- Cơ bản: họ tên, ngày sinh, email, điện thoại, địa chỉ hiện tại, **quê quán**, giới tính, summary (+ **objective**).
- Skills.
- Kinh nghiệm: công ty, chức danh, thời gian, ngành, sản phẩm.
- Giáo dục: trường, chuyên ngành, chứng chỉ, ngôn ngữ.
- **Achievements & Training**.
- **References**.
- **Lương hiện tại / lương mong đợi**.
Không có PII trong brief; mọi ví dụ trong prompt/test/fixture phải tự bịa.

## Hiện trạng (Primary đã đọc, cần kiểm lại khi viết plan)
- Đã trích + lên UI: fullName, dateOfBirth, gender, location, summary (nhiều đoạn evidence); email/phone/url lấy bằng regex trong `llm-worker/.../contacts.py` trên TOÀN BỘ trang. Email/phone đầu tiên → primary; còn lại + url → `other` (verifier lưu `other:<label>` trong kết quả mapping, KHÔNG publish lên hồ sơ/UI).
- LLM v3 (engine `llm-extraction/2.0`, envelope 4) đã trích products/skills/education/languages/certificates. Bảng V18 đã có. **Chưa có code ghi/hiển thị** → các slice P-V3 **D2, D3, E1, E2a, E2b, F** (plan đã duyệt: `docs/specs/p-v3-plan.md` §U6) chưa làm. Thực tế DB: EXPERIENCE_PRODUCTS = 0 dòng.
- Địa chỉ: từ personal-info 3.3, hồ sơ lưu tỉnh chuẩn (`mapping/api/Provinces`, `PersonalInfoProvinces`) — tỉnh cũ bị quy về 34 tỉnh mới; nguyên văn còn trong metadata field. Search: `CATALOG.PROVINCES` (34, mã 2 số, CHECK `^[0-9]{2}$`) + `PROVINCE_ALIASES` (KIND NAME/OLD_NAME/ALIAS); `SEARCH.CANDIDATE_INDEX.PROVINCE_CODE`.
- Search v2 đã có bộ lọc gender/birthYear/languages/provinces; summary đã nằm trong `SEARCH_TEXT`.

## Quyết định đã chốt (10/12)
1. Làm TẤT CẢ: hoàn tất P-V3 D2→F (đưa mục v3 lên hồ sơ/UI) + các trường mới dưới đây.
2. **References** — mỗi người tham chiếu 1 dòng: họ tên, chức danh, công ty (nguyên văn), quan hệ nguyên văn + mã chuẩn (suy TẤT ĐỊNH ở backend bằng bảng tra, không LLM; CV không ghi quan hệ → null, KHÔNG suy đoán): `DIRECT_MANAGER, MANAGER, COLLEAGUE, SUBORDINATE, CLIENT, PARTNER, TEACHER, FRIEND, OTHER`; email, điện thoại; evidence theo trường; STATE/ORIGIN/DELETED như bảng V18. "Available upon request" (không có người cụ thể) → cờ trên hồ sơ, không tạo dòng.
   - **Được tìm kiếm** theo chức danh người tham chiếu: không bộ lọc riêng; khớp qua người tham chiếu xếp THẤP hơn khớp chức danh của chính ứng viên; kết quả có nhãn "Khớp qua người tham chiếu".
   - Sửa lỗi: email/điện thoại thuộc mục References KHÔNG được thành liên hệ (primary/other) của ứng viên.
3. **URL**: lấy MỌI link trong CV (regex trên text + **link nhúng trong PDF** — worker OCR đọc annotation link, KHÔNG đổi raw text; bỏ `mailto:`/`tel:`). Lưu bảng riêng: nguyên văn, chuẩn hóa, loại theo host (`LINKEDIN, GITHUB, FACEBOOK, PORTFOLIO, OTHER`), evidence/nguồn. Hồ sơ hiện link bấm được.
4. **Objective** tách khỏi summary (evidence nhiều đoạn như summary). Search: summary + objective đi vào **ô từ khóa chung, CÓ cộng điểm xếp hạng**, hiện đoạn khớp.
5. **Quê quán**: "Nơi sinh" cũng coi là quê quán. Lưu nguyên văn + tỉnh như CV ghi.
6. **Tỉnh**: lưu ĐÚNG tỉnh CV ghi (cũ hoặc mới), KHÔNG gộp khi lưu; **tạm ngưng quy đổi tỉnh cũ → mới** (không xóa code/bảng alias, chỉ không dùng). Dropdown: 34 tỉnh hiện hành + các tỉnh cũ đã sáp nhập (tỉnh trùng tên cũ/mới hiện 1 lần); khớp ĐÚNG tên (chọn "Hồ Chí Minh" KHÔNG kèm "Bình Dương"). MỘT ô chọn, khớp quê quán HOẶC địa chỉ hiện tại; khớp quê quán xếp cao hơn. Dữ liệu cũ: tính lại tỉnh từ nguyên văn đã lưu (không gọi LLM).
7. **Giới tính**: bỏ nguyên tắc cũ; dùng làm BỘ LỌC (giữ bộ lọc hiện có). Không chọn → không ảnh hưởng xếp hạng.
8. **Lương hiện tại/mong đợi**: lưu nguyên văn + CHUẨN HÓA tất định ở backend: min, max, mã tiền tệ ISO 4217, kỳ (MONTH/YEAR/HOUR), GROSS/NET, cờ thỏa thuận. Không chắc → để trống phần chuẩn hóa + issue cho HR, không đoán. Không quy đổi tỷ giá. Không tìm kiếm (dùng sau cho hoa hồng).
9. **Achievements & Training**: mỗi mục 1 dòng: loại (ACHIEVEMENT/TRAINING), tên, tổ chức, năm, evidence. Không tìm kiếm.
10. **UI hồ sơ**: mỗi nhóm Template 1 khối riêng, theo thứ tự: Cơ bản (gồm link, quê quán, objective) → Skills → Kinh nghiệm (+ sản phẩm/domain, ngành) → Giáo dục (trường/chuyên ngành, chứng chỉ, ngoại ngữ) → Achievements & Training → References → Lương. Không gộp khối.
11. **UI search + xếp hạng**: làm lại chuyên nghiệp, rõ ràng, không rối; đủ padding trong section; theo `frontend/DESIGN.md`/`PRODUCT.md` + Impeccable; hiển thị lý do khớp (gồm nhãn người tham chiếu, đoạn summary/objective khớp).
12. Chạy lại LLM cho TOÀN BỘ CV cũ (chủ dự án chạy; cần runbook + Batch API nếu có sẵn).
13. NGOÀI phạm vi: xuất Excel theo Template (không làm, không để sau). Lỗi "bật V2 không thấy gợi ý/chip" để sau (DB có 669 dòng SUGGESTIONS, 325/337 kinh nghiệm có TITLE_ID; chưa chẩn đoán runtime).

## Yêu cầu với plan
- Nguyên tắc hợp đồng giữ như P-V3: backend (verifier) trước, worker sau; engine/config/envelope MỚI cho trường mới, payload cũ giữ nguyên byte/digest; verifier KHÔNG nới quy tắc evidence; mục sai → bỏ mục + issue có mã, chỉ lỗi cấu trúc làm hỏng cả kết quả. Chuẩn hóa (quan hệ, lương, loại link, tỉnh) làm trong Spring, tất định, có test.
- Publish theo chính sách nguồn U2/U5 đã có (DIRECT/REVIEW, không ghi đè dòng HR, không proposal trùng); HISTORY; API sửa/xác nhận/xóa/thêm tay như P-V3 E1.
- Prompt LLM: chỉ ví dụ tự bịa; test khóa prompt (sha256) cập nhật có chủ đích; bench do CHỦ DỰ ÁN chạy trên CV thật, agent chỉ nhận số tổng hợp. Không được làm giảm chỉ số hiện có (vị trí 0,93/0,96…).
- Không ghi log nội dung CV/PII (kể cả của người tham chiếu).
- Chia slice ≤ ~400 dòng code/PR, xếp chồng, Draft PR; ghi bảng slice (branch/base/check affected/~dòng). Gợi ý thứ tự: P-V3 D2 → D3 → E1 → schema TF → hợp đồng backend TF → llm-worker TF → OCR link nhúng → publish/chuẩn hóa TF → tỉnh → search → API → UI hồ sơ → UI search → rerun + runbook.
- Cập nhật AGENTS/policy nếu có câu nhắc "không dùng gender để lọc" (thay đổi rules → nêu rõ trong plan để duyệt).
- Open Questions: ghi rõ khuyến nghị in đậm; không tự quyết ngoài brief.

## Open Questions đã biết
- Giới tính: Primary hiểu "chọn Nữ ⇒ chỉ hiện ứng viên nữ" (hành vi lọc hiện có) — xác nhận lại với chủ dự án trong plan.
