# Plan Search v2 — tìm kiếm & xếp hạng theo vị trí làm việc

Ngày 02/12/2026 · Mức 3 (schema, API mới, dữ liệu cá nhân trong bộ lọc) · Base `origin/develop` @ 594952b
Nguồn: `docs/search/search-v2-brief.md`, `search-v2-design.md`, `search-v2-analysis.md`.
Trạng thái: **ĐÃ DUYỆT 02/12/2026** (chủ dự án: "duyệt, theo đề xuất"). Không dependency mới.
Bổ sung của chủ dự án: PR mở Draft với base `develop`; Codex dùng `gpt-6.2-sol` medium nếu CLI có, không thì `gpt-6.1-sol` medium
(kiểm 02/12: codex-cli 0.164.0 chưa có 6.2 ⇒ dùng 6.1).

## 1. Đối chiếu design với code @594952b — chỗ phải chỉnh

Theo đọc code, chưa chạy. Cột "Xử lý" là đề xuất, duyệt cùng plan.

| # | Phát hiện | Xử lý |
|---|---|---|
| F1 | `EXPERIENCES.FUNCTION_CODES/SENIORITY_CODE/INDUSTRY_CODES` không tin được: `CandidateProfileRepository.updateExperience` ghi đè từ `DATA` khi HR sửa (giữ `TITLE_ID`, `linkCandidate` không áp lại vì ID không đổi); dòng chưa liên kết mang mã của bộ luật cũ | Nhóm tương đương và ngành đọc qua `TITLE_ID`/`COMPANY_ID` → `CATALOG.ENTRIES` (như `SearchIndexer` đang làm) |
| F2 | SQL phác thảo trộn mã của nhiều chức danh đã chọn: SALES+DIRECTOR và FINANCE+MANAGER sẽ khớp cả SALES+MANAGER | So từng cặp (nhóm nghề, cấp bậc) theo từng chức danh; bỏ mã `OTHER` |
| F3 | `ExperienceGroups` là Java, không chạy được trong SQL; `EXPERIENCES` không có cột chữ đã fold cho chip tự do | Bảng nhỏ `SEARCH.EXPERIENCE_INDEX` (§2) — khác design §3, xem Q6 |
| F4 | Con trỏ (nhóm, điểm, ID) không đủ: trong Chưa rõ còn xếp đúng trước tương đương | Con trỏ = (hạng 1–4, điểm, ID): EXACT, EQUIVALENT, UNKNOWN-đúng, UNKNOWN-tương đương |
| F5 | Chip chỉ có sản phẩm/domain: mọi vị trí chưa có sản phẩm thành Chưa rõ, tức gần như cả kho | Q5 |
| F6 | GET đưa tên/SĐT/năm sinh vào URL (log máy chủ web, lịch sử trình duyệt) | API v2 đều POST + JSON (CSRF sẵn có); UI giữ trạng thái bằng history state, không query string |
| F7 | `PersonalInfoProvinces` có 64 tên chuẩn (cả `Huế` và `Thừa Thiên Huế`), giữ cả tên mới lẫn cũ | Bảng quy đổi phủ đủ 64 tên; test đủ 63 tỉnh cũ và đủ 64 tên |
| F8 | Giới tính và ngày sinh HR sửa là chữ tự do | Giới tính: chỉ nhận `MALE/FEMALE/nam/nữ/male/female` sau fold; năm sinh: chỉ dạng ISO một phần (`YYYY[-MM[-DD]]`) hoặc `dd/MM/yyyy`; khác → null. Không suy đoán |
| F9 | Danh mục đổi không phát sự kiện cho module search | Làm mới `SUGGESTIONS` theo lịch (mặc định 15 phút) + đêm + admin rebuild; không thêm sự kiện liên module |
| F10 | `.gitignore` dòng 55 bỏ qua `docs/**` trừ `.md` ⇒ `search-v2-flow.png` bị ignore, quy tắc Git cấm force-add | Q8 |

## 2. Schema

`V19__search_v2_schema.sql` (V3 D2–F theo plan không có migration; nếu phiên khác chiếm V19 thì lấy số kế tiếp):

- `CATALOG.PROVINCES`: `CODE` (PK), `NAME`, `NAME_FOLDED`, `ACTIVE`. `CATALOG.PROVINCE_ALIASES`:
  `ALIAS_FOLDED` (PK), `PROVINCE_CODE` FK, `KIND` IN (`NAME`,`OLD_NAME`,`ALIAS`). Tách bảng vì một tỉnh mới có nhiều tên.
- `SEARCH.CANDIDATE_INDEX` thêm (nullable, null = Chưa rõ): `PROVINCE_CODE`, `BIRTH_YEAR`, `GENDER` (CHECK MALE/FEMALE),
  `LANGUAGE_CODES text[]` (null khi không có dòng ngôn ngữ), và cho tìm chính xác `NAME_FOLDED`, `EMAIL_NORMALIZED`, `PHONE_NORMALIZED`.
- `SEARCH.EXPERIENCE_INDEX`: `EXPERIENCE_ID` (PK), `CANDIDATE_ID` (FK cascade), `GROUP_ID` (đại diện từ `ExperienceGroups`),
  `TITLE_FOLDED`, `COMPANY_FOLDED`. Khớp ID vẫn trên `EXPERIENCES`; thiếu dòng index → coi vị trí là nhóm riêng.
- `SEARCH.SUGGESTIONS`: loại (TITLE/COMPANY/PRODUCT/DOMAIN), ID hoặc mã/chữ, nhãn, chữ đã fold, số ứng viên, tập đoàn mẹ.
- Index: GIN trigram (`EXPERIENCE_PRODUCTS.NAME_FOLDED`, `SUGGESTIONS`, `TITLE_FOLDED`, `COMPANY_FOLDED`), `text_pattern_ops`
  cho gợi ý, B-tree/GIN cho cột lọc. COMMENT tiếng Việt đủ; `docs/db` sinh lại bằng tbls.

`V20__search_seed_provinces.sql`: dữ liệu 63→34 + bí danh. Tách riêng để **chỉ PR này** chờ duyệt danh sách (Q4).

## 3. Quy tắc tìm

- Cùng một dòng vị trí; OR trong loại, AND giữa các loại. `sản phẩm` và `domain` là hai tiêu chí, có thể do hai sản phẩm của cùng vị trí.
- Mỗi tiêu chí cho MATCH / UNKNOWN / NO. Một NO ⇒ bỏ vị trí. Có/không có sản phẩm xét theo `GROUP_ID` (không theo từng CV).
- Vị trí tốt nhất = (hạng, điểm, ID); ứng viên lấy vị trí đó, không cộng. Một ứng viên ra một dòng.
- Chưa liên kết danh mục (`TITLE_ID`/`COMPANY_ID` null) ⇒ không khớp chip có ID (theo `unknown[]` của design); chip chữ tự do bù phần này.
- Điểm = trung bình tiêu chí vị trí đã nhập, trọng số bằng nhau; tiêu chí UNKNOWN = 0. Chỉ có bộ lọc ⇒ điểm 0, xếp theo ID.
- Lọc: khác giá trị đã biết ⇒ loại; null ⇒ UNKNOWN + `unknown[]`. Không vào điểm.
- `matches[].evidence` = tham chiếu (experienceId/productId, trường, documentId); không kèm đoạn văn. Mở qua API chi tiết hiện có.
- Ngưỡng, trọng số, giới hạn đều ở `cv.search.v2.*` (`@ConfigurationProperties`, validate). Cờ `cv.search.v2.enabled=false` mặc định;
  tắt ⇒ 404, UI dùng trang D4a. Trước khi bật: chạy admin rebuild.

API (mẫu: `CandidateSearchController`, `SearchErrors`, security tập trung sẵn có):
`POST /api/candidates/search/v2` (tìm), `/v2/suggest`, `/v2/parse` (câu → chip), `/v2/person` (tên/SĐT/email);
`GET /api/candidates/search/v2/options` (34 tỉnh, ngôn ngữ, domain).

Module: mở rộng `candidate::catalog-links` (nhóm vị trí, giới tính/ngày sinh/email/SĐT/mã ngôn ngữ cho indexer); không thêm quan hệ module.

## 4. Slice / PR (branch `agent/sv2-…`, worktree `..\cv-compass-wt\sv2-…`, xếp chồng)

| # | Nội dung | Mức | ~dòng code | Check affected |
|---|---|---|---|---|
| S0a | ADR-0002, 4 file `search-v2-*`, plan này | 2 | docs | link/`git diff --check` |
| S0b | Bộ 30–50 câu + hồ sơ giả (JSON test), script đo, **mốc D4a** | 3 | ~350 | test đo mới |
| S1a | V19 + docs/db + sửa assertion đếm migration | 3 | ~200 SQL | `*Migration*`, full backend, tbls diff |
| S1b | Indexer điền cột mới + `EXPERIENCE_INDEX` + mở rộng CatalogLinks | 3 | ~350 | `SearchIndex*`, `ExperienceGroups*`, Modulith |
| S1c | V20 dữ liệu tỉnh + test phủ (chờ Q4) | 3 | ~150 SQL | migration, test tỉnh |
| S2 | Gợi ý + làm mới theo lịch | 3 | ~350 | test gợi ý |
| S3a | Cờ, DSL, validate, SQL khớp vị trí + bộ lọc | 3 | ~400 | search v2, D4a giữ nguyên |
| S3b | Phân nhóm, điểm, con trỏ, lý do, `unknown[]`, search-api.md | 3 | ~400 | như trên |
| S4 | Tách câu → chip; tìm tên/SĐT/email | 3 | ~350 | test parse/person |
| S5a | UI ô tìm, gợi ý, chip | 2 | ~400 | prettier/vitest/lint/build |
| S5b | UI bộ lọc, 3 nhóm, lý do, evidence + browser test | 2 | ~400 | như trên |
| S6 | Đo v2, chỉnh ngưỡng, 100k CV giả (opt-in, không vào suite thường), runbook bật/tắt | 3 | ~250 | test đo; full gate |

S0b dùng test Java (mẫu `CandidateSearchPerformanceIntegrationTests`) trên schema cô lập, chạy cả D4a và v2, in một dòng số tổng hợp.
Với dữ liệu thật: S6 thêm script Python gọi HTTP, chủ dự án tự chạy, chỉ in số tổng hợp.
D4a không có lọc giới tính/năm sinh/ngôn ngữ ⇒ đo theo phần câu nó hỗ trợ và báo riêng hai tập (chung / toàn bộ).
Chín ca bắt buộc ở design §10 là test tích hợp; gán vào S2–S4.

## 5. Cách làm

- Mỗi slice: Codex viết code+test → verifier affected → reviewer 1 lượt + 1 delta → commit/push → Draft PR. Model: Q7.
- Hết 2 lượt Codex (script chặn): chủ dự án cho mở thêm lượt. Tôi làm bằng task-id mới (`…-b`, worktree riêng, nối tiếp commit trước),
  không sửa `codex-task.ps1`; ghi trong PR. Giới hạn review (còn Critical/High sau delta ⇒ dừng hỏi) vẫn giữ nguyên.
- S1a, S1b, S3: chạy thêm full backend (FK mới hay làm hỏng TRUNCATE/đếm migration ở suite khác). Full gate một lần ở S6, tuần tự.
- CI chỉ chạy trên PR có base `develop`; PR xếp chồng báo NOT VERIFIED tới khi được retarget.

## 6. Rủi ro

- Song song V3 D2/D3: cùng chạm `CatalogLinkRepository`/`CatalogLinks`. Sửa gọn, thêm method; merge trước thì rebase bên sau.
- Bảng sản phẩm/ngôn ngữ còn rỗng ⇒ kết quả thật chưa có sản phẩm tới khi D2/D3/F xong; test chèn dữ liệu giả.
- Hiệu năng với 500k vị trí chưa đo: `EXPLAIN` ở S3, đo 100k ở S6; không đạt thì đưa số và hỏi, không tự thêm hạ tầng.
- Bảng index chậm cập nhật khi listener lỗi (chỉ log) ⇒ đối soát đêm có sẵn; khớp ID không phụ thuộc index.
- PII trong `CANDIDATE_INDEX` (tên/email/SĐT đã chuẩn hóa): không log, xóa theo ứng viên qua FK cascade.

## 7. Câu hỏi đã chốt theo khuyến nghị (in đậm)

1. Vị trí có sản phẩm nhưng không khớp? **Loại.** Vị trí không có sản phẩm (xét cả nhóm) → Chưa rõ.
2. Chip domain khớp cả ngành công ty? **Có, nhưng chỉ 6 mã trùng tên**: FMCG, FOOD_BEVERAGE, LOGISTICS, AGRICULTURE, MANUFACTURING,
   CONSTRUCTION_REAL_ESTATE. Bỏ `OTHER`. Các mã còn lại (BANKING, HEALTHCARE…) khác tên với bảng ngành; không tự quy đổi.
3. Thứ tự với V3 D2/D3/F? **Song song**; search giữ số V19/V20.
4. Nguồn bảng 63→34? **Nghị quyết 202/2025/QH15** (12/06/2025), mã theo **Quyết định 19/2025/QĐ-TTg** (30/06/2025). Primary lập bảng
   từ toàn văn, **chủ dự án duyệt từng dòng trong PR S1c trước khi merge**.
5. Chip chỉ có sản phẩm/domain: có liệt kê mọi người thiếu sản phẩm vào Chưa rõ không? **Không**; chỉ đưa vào Chưa rõ khi vị trí
   khớp thật ít nhất một tiêu chí chức danh/công ty/chữ tự do.
6. Thêm `SEARCH.EXPERIENCE_INDEX` và 3 cột tên/email/SĐT chuẩn hóa vào `CANDIDATE_INDEX`? **Đồng ý**: cần cho gom nhóm đúng hàm,
   chữ tự do và tìm chính xác; không có thì phải viết luật fold/gộp thứ hai trong SQL.
7. `gpt-6.2-sol` không có trong `codex debug models` (codex-cli 0.164.0; gần nhất là `gpt-6.1-sol`); lần thử 19/11 trả 400 với
   tài khoản ChatGPT. **Dùng `gpt-6.1-sol` medium**; nếu tài khoản/CLI đã đổi thì báo, tôi thử 6.2 trên task nháp trước.
8. `search-v2-flow.png` bị ignore: **chủ dự án tự chạy `git add -f` đúng một file này (02/12/2026)**; agent không force-add, `.gitignore` giữ nguyên.
