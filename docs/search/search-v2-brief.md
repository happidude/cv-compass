# Brief phase Search v2 — Tìm kiếm & xếp hạng theo vị trí làm việc

Ngày: 02/12/2026. Base: `develop` @594952b (đã có V3 slice A–D1). Mức 3 — đổi schema DB, API search mới, dữ liệu cá nhân (giới tính/năm sinh) trong bộ lọc. **Primary viết plan và DỪNG chờ chủ dự án duyệt.**

## Tài liệu đầu vào (đọc trước, là spec)
- `docs/search/search-v2-design.md` — thiết kế đã thống nhất (nguồn sự thật cho phase này) + `search-v2-flow.png`.
- `docs/search/search-v2-analysis.md` — phân tích, lý do chọn, quyết định của chủ dự án 01–02/12.
- Hiện trạng: `docs/search/search-api.md`, `docs/adr/ADR-0001-search-normalization.md`, `docs/specs/p-v3-plan.md` (mục CẬP NHẬT U1–U6).

## Mục tiêu / acceptance
1. Chức danh + công ty (+ tập đoàn mẹ) + sản phẩm/domain khớp trên **cùng một dòng vị trí** (`CANDIDATE.EXPERIENCES` + `EXPERIENCE_PRODUCTS`); gom về nhóm vị trí bằng `ExperienceGroups` hiện có (không viết luật gộp thứ hai); điểm ứng viên = vị trí tốt nhất, không cộng nhiều vị trí. Không còn khớp chéo.
2. Kết quả chia 3 nhóm cố định: Khớp đúng → Tương đương (`FUNCTION_CODES` giao + `SENIORITY_CODE` bằng, lấy từ mục danh mục của chức danh đã chọn) → Chưa rõ (thiếu dữ liệu, ghi rõ thiếu gì). Biết không khớp → loại.
3. Tập đoàn mẹ mặc định bật, công ty con xếp thấp hơn (0,7), chip tắt được. Sản phẩm khớp tên gần đúng (trigram, ngưỡng cấu hình).
4. Bộ lọc cấp ứng viên: tỉnh theo **34 tỉnh mới** (chọn tỉnh mới ra cả ứng viên ở các tỉnh cũ đã sáp nhập; nguồn: địa chỉ hiện tại, không có thì địa điểm vị trí khi trường này tồn tại), **khoảng năm sinh**, giới tính, ngôn ngữ (có tất cả mã đã chọn). Chỉ lọc, không vào điểm, không suy đoán.
5. Autocomplete (`SEARCH.SUGGESTIONS`: khớp đầu chữ + trigram, nhãn loại, số ứng viên) là đường chính; gõ cả câu + Enter → tách `-`/`,`/`|` → n-gram tra `=` bí danh đã fold → cụm dài nhất → chip; không tra được → gợi ý gần đúng / chip chữ tự do.
6. Tìm theo tên/SĐT/email: khớp chính xác trên giá trị chuẩn hóa, không xếp hạng.
7. Kết quả có `group`, `bestExperience`, `matches[]` (kiểu khớp + tham chiếu evidence), `unknown[]`, `aiSuggested`, `score`; phân trang con trỏ ổn định. API mới sau cờ cấu hình, API D4a giữ nguyên để so/quay lại.
8. Bộ câu hỏi chuẩn 30–50 câu + bộ hồ sơ giả (tự bịa, bối cảnh headhunter lương 50–200 tr/tháng) + script đo Precision@10, nDCG@10, Recall@30, số khớp chéo; đo **mốc D4a trước**, rồi đo v2. Mục tiêu: khớp chéo = 0, ba chỉ số cao hơn mốc; p95 < 1 s tìm, < 150 ms gợi ý trên dữ liệu giả 100k CV (đề xuất, đo thật).
9. ADR-0002 ghi quyết định lọc giới tính/năm sinh (nội dung ở phụ lục §12 của design); cập nhật `search-api.md` cho API mới.
10. UI `/search` theo `frontend/DESIGN.md` (Impeccable), tiếng Việt: ô tìm + gợi ý + chip (sửa/xóa, nút tắt tập đoàn mẹ), bộ lọc (dropdown tỉnh có ô tìm, từ năm–đến năm, giới tính, ngôn ngữ), 3 nhóm kết quả, lý do + xem evidence. Giữ quyết định 28/11: chip/checkbox tìm ngay; ô chữ tìm khi bấm nút/Enter; chưa có điều kiện → hiện hướng dẫn.

## Gợi ý chia slice (Primary tự quyết trong plan; PR ≤ ~400 dòng code, xếp chồng)
- S0a ADR-0002 + docs. S0b bộ câu hỏi/hồ sơ giả + script đo + baseline D4a.
- S1 migration: `CATALOG.PROVINCES` (63→34 + bí danh), cột lọc mới trong `SEARCH.CANDIDATE_INDEX` (tỉnh mới, năm sinh, giới tính, mã ngôn ngữ), `SEARCH.SUGGESTIONS`, index (GIN trigram `EXPERIENCE_PRODUCTS.NAME_FOLDED`, `text_pattern_ops`…) + indexer điền cột.
- S2 API gợi ý + làm mới gợi ý. S3 API search v2 (DSL, SQL cùng vị trí, gom nhóm, bộ lọc, 3 nhóm, điểm, lý do, con trỏ, cờ). S4 phân tích câu → chip. S5 UI. S6 đo v2 + chỉnh ngưỡng.
- V3 D2/D3/F chưa merge ⇒ bảng sản phẩm/ngôn ngữ còn rỗng: test chèn dữ liệu giả thẳng vào bảng; không chặn phase.

## Nguyên tắc bắt buộc
- Không xóa/ghi đè PDF gốc, raw text; không bịa dữ liệu; không tự gộp ứng viên; backend nắm quyền ghi DB.
- Không log câu tìm, tên, SĐT, email, nội dung CV, giá trị trích xuất; log chỉ mã + số đếm + thời gian.
- Giới tính/năm sinh chỉ lọc, không xếp hạng, không gửi cho AI. Không AI trong luồng search phase này.
- Test chỉ dùng dữ liệu tự bịa. Agent không đọc CV/OCR/gold thật, không đọc key hay `.env*` thật.
- Migration Flyway bất biến; giữ quy ước tên HOA có ngoặc kép, COMMENT tiếng Việt, `docs/db` sinh bằng tbls.
- Bảng quy đổi 63→34 tỉnh: không tự suy; lấy theo văn bản chính thức và để chủ dự án duyệt danh sách trước khi merge.

## Check
- Mỗi slice: check affected theo `VERIFICATION.md` (backend Java 25 + PostgreSQL 17 test container; frontend lint/test/build).
- Full gate một lần trên PR cuối, chạy tuần tự (máy từng hết RAM).

## Câu hỏi để Primary đưa vào plan (chờ chủ dự án chốt)
1. Vị trí có sản phẩm nhưng không khớp: loại (đề xuất) hay Chưa rõ?
2. Chip domain khớp cả `INDUSTRY_CODES` của vị trí (đề xuất) hay chỉ `DOMAIN_CODE` của sản phẩm?
3. Thứ tự với V3 D2/D3/F: làm song song (đề xuất) hay chờ?
4. Nguồn và người duyệt bảng quy đổi 63→34 tỉnh.
