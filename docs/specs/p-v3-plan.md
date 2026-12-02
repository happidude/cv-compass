# Plan P-V3 — dữ liệu trích xuất v3 có cấu trúc

Ngày 30/11/2026 · Mức 3 · Base `develop` @ 17f0306 · Nguồn: brief `p-v3-structured-data-brief.md` (chủ dự án duyệt hướng 30/11).
Trạng thái: CHỜ "duyệt plan". Không dependency mới.

## 0. Quyết định thiết kế chính (cần duyệt cùng plan)

1. **Engine mới `llm-extraction/2.0` + config `schemaVersion 5`** (file `mapping/llm-extraction-config-v2.json`,
   revision `llm-extraction-v2-r1`) = config v4 + khối `extended`. Worker v2 vẫn claim `llm-extraction/1.0`,
   body claim/result **giữ nguyên byte**; worker v3 claim `llm-extraction/2.0`. `ready()` lọc job theo engine
   worker xin (hiện hard-code 1.0). Lý do: worker v2 không bao giờ nhận nhầm job v3 (tránh 422 lãng phí lượt).
   Protocol giữ `cv-compass.llm-mapping/1.0`.
2. **Envelope kết quả mới `schemaVersion 4`** (record riêng `ExtendedMappingResult` = toàn bộ trường của
   envelope 3 + `extended`). Record v3 `PersonalInfoMappingResult` **không đụng** ⇒ digest/payload 1–3 không đổi.
3. **Fold dùng chung**: candidate không được phụ thuộc catalog (catalog → candidate::catalog-links ⇒ vòng),
   mapping cũng không. Đề xuất tách module mới `com.cvcompass.backend.text` (allowedDependencies `{}`), chứa
   thuật toán Fold nguyên văn; `catalog.Fold.fold` ủy quyền sang đó (mọi caller catalog giữ nguyên).
   Đây là thay đổi ranh giới module (policy Level B) ⇒ nêu rõ để duyệt.
4. **Bảng tra domain** đặt trong `mapping/api` (named interface `mapping::results`, candidate đã được phép dùng),
   migration seed cùng mã vào `CATALOG.TAXONOMY_CODES` (KIND `DOMAIN`); test so khớp Java ↔ DB.
5. **Mở rộng CHECK `CANDIDATE.PROPOSALS.KIND`** thêm `EXTENDED` (ngoài danh sách đã phê duyệt — xin duyệt).

## 1. Sơ đồ bảng (migration `V18__candidate_structured_extraction.sql`)

Cột chung cả 5 bảng (theo EXPERIENCES, thêm thời gian):

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| ID | BIGINT GENERATED ALWAYS AS IDENTITY | PK |
| CANDIDATE_ID | BIGINT NOT NULL | FK `CANDIDATE.PROFILES(CANDIDATE_ID)` |
| EVIDENCE | JSONB NOT NULL DEFAULT '{}' | object; `{field:{extractionId,page,start,end,text}}` |
| STATE | VARCHAR(16) NOT NULL | IN (UNVERIFIED, CONFIRMED, EDITED) |
| ORIGIN | VARCHAR(8) NOT NULL | IN (MAPPING, USER) |
| DOCUMENT_ID | BIGINT NULL | FK `INGESTION.DOCUMENTS(ID)` |
| RESULT_ID | BIGINT NULL | FK `MAPPING.RESULTS(ID)` |
| DELETED | BOOLEAN NOT NULL DEFAULT false | |
| CREATED_AT / UPDATED_AT | TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP | |
| — | CHECK | `ORIGIN<>'MAPPING' OR (DOCUMENT_ID IS NOT NULL AND RESULT_ID IS NOT NULL)` |
| — | INDEX | `IX_<T>_CANDIDATE_DOCUMENT (CANDIDATE_ID, DOCUMENT_ID)` |

Cột riêng (mọi `*_RAW` TEXT, NFC, CHECK có ký tự khác khoảng trắng khi NOT NULL; `*_FOLDED` = `Fold.fold(raw)`):

- **EXPERIENCE_PRODUCTS**: EXPERIENCE_ID UUID NOT NULL FK `EXPERIENCES(ID)`; NAME_RAW/NAME_FOLDED NOT NULL;
  CLIENT_RAW/CLIENT_FOLDED (cùng null); DOMAIN_KIND VARCHAR(16) GENERATED ALWAYS AS ('DOMAIN') STORED;
  DOMAIN_CODE VARCHAR(64) NULL, FK (DOMAIN_KIND, DOMAIN_CODE) → `CATALOG.TAXONOMY_CODES(KIND,CODE)`
  (theo mẫu PARENT_KIND của CATALOG.ENTRIES); DOMAIN_OTHER_LABEL VARCHAR(40),
  CHECK `COALESCE(DOMAIN_CODE='OTHER',false) = (DOMAIN_OTHER_LABEL IS NOT NULL)`.
  Index `IX_EXPERIENCE_PRODUCTS_EXPERIENCE (EXPERIENCE_ID)`; unique `(EXPERIENCE_ID, NAME_FOLDED) WHERE NOT DELETED`.
- **SKILLS**: NAME_RAW/NAME_FOLDED NOT NULL; unique `UQ_SKILLS_ACTIVE (CANDIDATE_ID, NAME_FOLDED) WHERE NOT DELETED`.
- **EDUCATIONS**: SCHOOL_RAW/SCHOOL_FOLDED, DEGREE_RAW, DEGREE_LEVEL VARCHAR(16) CHECK IN (bảng dưới),
  MAJOR_RAW/MAJOR_FOLDED, START_DATE DATE, START_PRECISION, END_DATE, END_PRECISION (YEAR|MONTH như EXPERIENCES);
  CHECK SCHOOL_RAW hoặc DEGREE_RAW có giá trị; CHECK `(DEGREE_RAW IS NULL) = (DEGREE_LEVEL IS NULL)`;
  CHECK START_DATE ≤ END_DATE khi cả hai có. Không unique (giống EXPERIENCES).
- **LANGUAGES**: LANGUAGE_RAW/LANGUAGE_FOLDED NOT NULL, LANGUAGE_CODE CHAR(2) NULL CHECK `~ '^[a-z]{2}$'`,
  LEVEL_RAW; LANGUAGE_KEY GENERATED `COALESCE(LANGUAGE_CODE, LANGUAGE_FOLDED)` STORED;
  unique `(CANDIDATE_ID, LANGUAGE_KEY) WHERE NOT DELETED` (Tiếng Anh/English gộp theo mã).
- **CERTIFICATES**: NAME_RAW/NAME_FOLDED NOT NULL, ISSUER_RAW, YEAR SMALLINT CHECK 1950..2100;
  unique `(CANDIDATE_ID, NAME_FOLDED) WHERE NOT DELETED`.

Thay đổi khác trong V18: CHECK `TAXONOMY_CODES.KIND` + `DOMAIN`; seed 27 mã DOMAIN (version `domain-v0`);
`MAPPING.RESULTS` `CK_MAPPING_RESULT_SCHEMA` IN (1,2,3,4); `PROPOSALS.KIND` + `EXTENDED`.
Tên CHECK tự sinh (TAXONOMY_CODES, PROPOSALS) được tra trong DB test rồi ghi cứng. COMMENT tiếng Việt mọi bảng/cột.
`docs/db/*` sinh lại bằng tbls (không sửa tay) ⇒ có `CANDIDATE.<TABLE>.md` mới. Index trigram/gin: để phiên search.

## 2. Hợp đồng `extended` (engine 2.0)

Body result = 7 khóa cũ + `extended` (exact keys). Ví dụ tự bịa:

```json
"extended": {
  "products": [{"experience": 0, "name": "Ví Mây", "client": "Ngân hàng Sao Thủy",
    "domain": "Fintech / Thanh toán / Ví điện tử",
    "evidence": {"name": {"page":1,"start":120,"end":126,"text":"Ví Mây"},
                 "client": {"page":1,"start":133,"end":151,"text":"Ngân hàng Sao Thủy"}}}],
  "skills": [{"name": "Kotlin", "evidence": {"name": {"page":2,"start":10,"end":16,"text":"Kotlin"}}}],
  "education": [{"school": "Đại học Bách Khoa Giả Lập", "degree": "Kỹ sư", "major": "Tin học",
    "start": "2012", "end": "2017-06",
    "evidence": {"school": {...}, "degree": {...}, "major": {...},
                 "start": {"page":2,"start":40,"end":56,"text":"09/2012 – 06/2017"},
                 "end":   {"page":2,"start":40,"end":56,"text":"09/2012 – 06/2017"}}}],
  "languages": [{"language": "Tiếng Anh", "level": "IELTS 7.0", "evidence": {"language": {...}, "level": {...}}}],
  "certificates": [{"name": "Chứng chỉ Đám Mây Hư Cấu", "issuer": "Viện Mẫu", "year": "2021",
    "evidence": {"name": {...}, "issuer": {...}, "year": {...}}}]
}
```

Quy tắc verifier (dùng nguyên `evidence()`/`whitespace()`/`date()` hiện có, không nới):
- `evidence` keys = đúng tập trường khác null. name/client/school/degree/major/language/level/issuer/year:
  `value` = evidence sau gộp khoảng trắng. start/end học vấn: kiểm text = raw theo offset (value null như period),
  ngày `YYYY|YYYY-MM`, năm 1950..2100, start ≤ end. year chứng chỉ `YYYY` 1950..2100.
- `domain`: null, đúng nhãn bảng (NFC), hoặc `Khác: <nhãn>` (1..40 ký tự, 1 dòng, không trùng nhãn bảng) → `OTHER`+label.
- `experience`: số nguyên chỉ mục vào `experiences` của cùng body.
- **Lỗi cấu trúc** (sai kiểu/khóa, mảng vượt trần cứng 300) → 422 INVALID_RESULT cả kết quả.
  **Lỗi giá trị** → bỏ mục + issue server (thêm vào SERVER_ISSUE_CODES):
  `EXTENDED_EVIDENCE_INVALID`, `EXTENDED_VALUE_INVALID`, `EXTENDED_DATE_INVALID`, `PRODUCT_EXPERIENCE_UNLINKED`,
  `EXTENDED_TRUNCATED` (vượt `maxItems` của config: cắt + issue). Domain sai: chỉ bỏ domain + `PRODUCT_DOMAIN_INVALID`.
  Field issue: `products|skills|education|languages|certificates`.
- Config v5 `extended`: mỗi mục `{enabled, maxItems}`; mặc định products 200 (tổng), skills 100, education/languages/certificates 30.
  Mục tắt → bỏ + `FIELD_DISABLED`.
- Envelope 4 `extended`: products `{experienceLocalId:"llm-N", name, client, domainRaw, domainCode, domainOtherLabel, evidence}`,
  các mục khác giữ giá trị nguyên văn + evidence; DEGREE_LEVEL/LANGUAGE_CODE tính lúc publish (candidate).
- Tài liệu hợp đồng: `docs/contracts/llm-remote-extended.md`.

Worker (`pull`): bỏ chặn v3 ở PullConfig; mode v3 ⇒ claim `["llm-extraction/2.0"]`, `_definition` chấp nhận v5;
`compact_result` thêm `extended` chỉ khi engine 2.0; sản phẩm gắn vị trí bằng khớp DUY NHẤT (title, company)
trên mảng `experiences` cuối cùng, không khớp/nhập nhằng → bỏ + issue worker `PRODUCT_UNLINKED`.
Mode v2: test golden chứng minh body claim/result không đổi byte.

## 3. Bảng tra (tất định, trong code candidate)

**DEGREE_LEVEL** — so trên `Fold.fold(degree)`, theo thứ tự ưu tiên, khớp theo từ:
| Mã | Mẫu (đã fold) |
|---|---|
| DOCTOR | tien si, phd, ph.d, doctor, doctorate |
| MBA | mba, thac si quan tri kinh doanh |
| MASTER | thac si, master, msc, m.sc, m.eng, meng, m.a. |
| ENGINEER | ky su, engineer |
| BACHELOR | cu nhan, bachelor, bsc, b.sc, b.eng, beng, b.a., dai hoc |
| ASSOCIATE | associate |
| COLLEGE | cao dang |
| VOCATIONAL | trung cap, so cap, nghe, vocational |
| OTHER | còn lại (DEGREE_RAW khác null) |

**LANGUAGE_CODE** (ISO 639-1) — so `Fold.fold(language)` sau khi bỏ tiền tố `tieng `/`ngon ngu `, khớp nguyên chuỗi:
en: anh, anh van, anh ngu, english · vi: viet, vietnamese · ja: nhat, nhat ngu, japanese · ko: han, han quoc, korean ·
zh: trung, trung quoc, hoa, quan thoai, chinese, mandarin · fr: phap, french · de: duc, german · ru: nga, russian ·
es: tay ban nha, spanish · it: y, italian · pt: bo dao nha, portuguese · th: thai · lo: lao · km: khmer, campuchia ·
id: indonesia, indonesian · ms: malaysia, malay · ar: a rap, arabic · hi: hindi. Không khớp → null.

**DOMAIN** (`TAXONOMY_CODES` KIND=DOMAIN, version domain-v0; nhãn = `DOMAINS_V0` của worker):
BANKING Ngân hàng · FINTECH_PAYMENTS Fintech / Thanh toán / Ví điện tử · INSURANCE Bảo hiểm ·
SECURITIES_INVESTMENT Chứng khoán / Đầu tư · ECOMMERCE_RETAIL TMĐT / Bán lẻ · LOGISTICS Logistics / Vận tải / Chuỗi cung ứng ·
ERP ERP / Quản trị doanh nghiệp · CRM_MARKETING CRM / Bán hàng / Marketing · HRM HRM / Nhân sự ·
EDUCATION Giáo dục / EdTech · HEALTHCARE Y tế / HealthTech · PHARMA_MEDICAL Dược phẩm / Thiết bị y tế ·
FMCG FMCG / Hàng tiêu dùng · FOOD_BEVERAGE Thực phẩm & Đồ uống · AGRICULTURE Nông nghiệp / Thức ăn chăn nuôi ·
MANUFACTURING Sản xuất công nghiệp · CONSTRUCTION_REAL_ESTATE Xây dựng / Bất động sản · ENERGY Năng lượng / Dầu khí ·
TELECOM Viễn thông · MEDIA_GAME Truyền thông / Giải trí / Game · TRAVEL_HOSPITALITY Du lịch / Khách sạn / Hàng không ·
AUTOMOTIVE Ô tô / Xe máy · GOVERNMENT Chính phủ / Dịch vụ công · CYBERSECURITY An ninh mạng ·
CLOUD_DEVOPS Hạ tầng / Cloud / DevOps · DATA_AI Dữ liệu / AI · OTHER Khác.

## 4. Publish / proposal / gộp trùng (theo nguyên tắc experiences)

Trong cùng giao dịch `PublicationService.publish` (khóa document + revision như hiện tại), cho envelope 4:
- **Sản phẩm** đi theo vị trí: khi experiences của tài liệu được thay (`initial` hoặc `replaceExperiences`),
  sản phẩm của các vị trí bị supersede cũng supersede (DELETED, giữ STATE/ORIGIN); sản phẩm mới gắn UUID vị trí
  vừa chèn qua `experienceLocalId`. Khi experiences đi vào PROPOSALS, sản phẩm nhúng vào DATA của proposal
  vị trí đó (`products`), ACCEPT/EDIT proposal ⇒ chèn sản phẩm UNVERIFIED/MAPPING gắn vị trí; `products` bị
  tách khỏi DATA trước khi ghi EXPERIENCES. localId không tìm thấy ⇒ bỏ (không gắn bừa).
- **Skills/educations/languages/certificates**, theo từng mục: thay trực tiếp khi `initial` hoặc (tài liệu đã
  PUBLISHED và không có dòng được bảo vệ của mục đó trong tài liệu — bảo vệ = STATE≠UNVERIFIED hoặc ORIGIN≠MAPPING,
  kể cả tombstone HR). Thay = supersede các dòng UNVERIFIED/MAPPING của tài liệu rồi chèn mới.
  Ngược lại ⇒ 1 proposal `KIND=EXTENDED`, DATA `{section, items[]}` (bỏ trùng với proposal OPEN y hệt).
- **Gộp trùng trong ứng viên** (skills/certificates theo NAME_FOLDED, languages theo LANGUAGE_KEY): khi chèn,
  nếu đã có dòng hoạt động cùng khóa (bất kể tài liệu) ⇒ bỏ qua mục mới (giữ evidence đầu tiên); trùng tombstone
  HR ⇒ đưa vào proposal thay vì hồi sinh. Unique index là chốt chặn cuối.
- Mọi chuỗi NFC trước khi ghi; `*_FOLDED`, DEGREE_LEVEL, LANGUAGE_CODE tính trong code; HISTORY ghi qua
  `revisions.revision` (Profile có thêm `extended` nên before/after đủ); phát `CandidateChanged` như cũ.
- Log/issue chỉ có mã + số đếm.

## 5. API + màn hình

- `GET /api/candidates/{id}` → Profile thêm `extended {products[], skills[], educations[], languages[], certificates[]}`
  (dòng chưa xóa; product ẩn nếu vị trí đã xóa). Mỗi mục: id, state, origin, documentId, resultId, giá trị, evidence.
- `POST /api/candidates/{id}/extended/{section}` `{version, itemId?, operation: SAVE|CONFIRM|DELETE, data?}` → Profile
  (cùng quyền USER/ADMIN và optimistic version như `/experiences`). SAVE dòng mapping ⇒ EDITED/USER, giữ evidence
  của trường không đổi, bỏ evidence trường đã sửa; thêm tay ⇒ EDITED/USER không evidence. Trùng khóa ⇒ 409
  `DUPLICATE_VALUE`. Product cần `experienceId` thuộc ứng viên; domain = mã bảng hoặc OTHER+nhãn.
  HISTORY action `<OP>_<SECTION>` (vd `SAVE_SKILL`).
- `GET /api/candidates/domains` → `[{code,label}]` cho form.
- `POST /api/candidates/{id}/proposals/{pid}` hiện có: KIND EXTENDED chỉ ACCEPT/REJECT (EDIT → 400);
  ACCEPT chèn mục CONFIRMED/MAPPING, bỏ qua mục trùng.
- UI (profile-page, Tiếng Việt, theo DESIGN.md + Impeccable): trong mỗi thẻ vị trí thêm khối "Sản phẩm / Domain";
  sau Kinh nghiệm thêm mục Kỹ năng, Học vấn, Ngoại ngữ, Chứng chỉ. Mỗi giá trị có chip evidence mở SourcePane
  (dùng `EvidenceButton`/`selectEvidence` sẵn có), badge trạng thái, nút Xác nhận/Sửa/Xóa, "Thêm".
  ProposalsSection hiển thị proposal EXTENDED. Không thêm thư viện.

## 6. OCR lại + remap v3

- **OCR lại** (module ingestion, ADMIN):
  `POST /api/admin/documents/{id}/ocr-reruns` → 202 `{jobId, generation}`; 409 `OCR_JOB_ACTIVE` / `OCR_NOT_ADMITTED`; 404.
  `POST /api/admin/batches/{batchId}/ocr-reruns` → `{selected, queued, skippedActive, skippedNotAdmitted}` (≤ 1000 tài liệu/đợt).
  Khóa dòng document → kiểm không có job PENDING/PROCESSING → profile từ `OcrAdmissionPolicy` hiện hành →
  generation = MAX(GENERATION của tài liệu)+1 → tạo job qua phần dựng snapshot tách từ `OcrEnqueueService`.
  Unique `UQ_OCR_ACTIVE_DOCUMENT` là chốt chặn (lỗi ⇒ 409). Không sửa/xóa PDF, job, attempt, extraction cũ.
  OCR xong ⇒ extraction mới ⇒ mapping scan hiện có ⇒ publish (stale-check giữ bản mới nhất; HR đã sửa ⇒ proposal).
- **Remap v3**: dùng `MAPPING.REMAP_RUNS` sẵn có (chốt CONFIG_ID lúc tạo). Bổ sung: `ready()` theo engine,
  ISSUE_CODES thêm mã mới, test tích hợp remap với config v5 ⇒ job engine 2.0 ⇒ worker giả ⇒ result 4 ⇒ publish.
- Runbook `docs/llm/p-v3-runbook.md`: cấu hình `cv.mapping.definition-file`/`revision` cho config v2,
  env llm-worker (`CVC_LLM_EXTRACTION=v3` + điều kiện sẵn có rules v4/whole/quote/clean), remap, OCR lại.

## 7. Slice / PR (xếp chồng, mỗi PR ≤ ~400 dòng code không tính test)

| # | Branch `agent/pv3-…` | Nội dung | Check affected |
|---|---|---|---|
| A | `a-schema` | Copy brief → `docs/specs/p-v3-structured-data-brief.md`; V18; module `text` + Fold ủy quyền; DegreeLevels/LanguageCodes/DomainLabels + test; docs/db tbls | Gradle: migration/Fold/Modulith/lookup tests; tbls diff |
| B | `b-contract` | Config v5 + engine 2.0, claim/ready theo engine, verifier `extended`, envelope 4, CompletedMappings đọc 4, docs/contracts | Gradle: verifier/remote/MappingVersions tests |
| C | `c-worker` | llm-worker pull v3 + golden v2 + e2e worker giả ↔ fixture hợp đồng | WSL py3.14 unittest + ruff |
| D1 | `d1-publish` | Repository 5 bảng, publish trực tiếp/thay thế/gộp trùng/gắn sản phẩm, Profile.extended | Gradle: publication tests |
| D2 | `d2-proposals` | Proposal EXTENDED + sản phẩm nhúng proposal vị trí + decide | Gradle: review/publication tests |
| E1 | `e1-api` | API sửa/xác nhận/xóa/thêm tay + domains + history | Gradle: controller/service tests |
| E2 | `e2-ui` | UI các mục + evidence + form + proposal EXTENDED + mocks | prettier, vitest affected, lint/typecheck |
| F | `f-rerun` | OCR lại (admin) + remap v3 + runbook | Gradle: ingestion/remap tests |

Implementer = Codex (`scripts/codex-task.ps1`, ≤2 lần gọi/slice) → verifier (affected) → reviewer 1 lượt + 1 delta.
Full gate `scripts/full-gate.ps1` một lần trên F, chạy tuần tự từng phần; thiếu RAM ⇒ NOT VERIFIED, không chạy lại.

## 8. Rủi ro và cách kiểm

- Vòng phụ thuộc module (Fold) → module `text` + `ModulithArchitectureTests`.
- Digest/payload cũ → test so digest envelope 1–3 với fixture cũ; golden body worker v2.
- Nới verifier → reviewer đối chiếu: chỉ thêm nhánh, `evidence()` không đổi; test âm (lệch offset, value≠evidence,
  ngày sai, domain lạ, index sai, vượt trần) → bỏ mục + issue, cấu trúc sai → 422.
- Ghi đè dữ liệu HR → test publish lần 2 với dòng CONFIRMED/EDITED/USER/tombstone ⇒ proposal, dòng giữ nguyên.
- Sản phẩm gắn sai vị trí → test localId, vị trí nhập nhằng ở worker, product khi experience đi proposal.
- Edge gộp trùng giữa 2 tài liệu: dòng giữ lại thuộc tài liệu E; khi E được thay, kỹ năng chỉ còn ở D sẽ mất tới lần
  publish D kế tiếp (remap toàn bộ xử lý lại). Ghi Follow-up.
- Tên CHECK tự sinh → tra trong DB test trước khi viết migration.
- `frontend/tests/fixtures/llm-remote` được test backend đọc → cập nhật cùng slice đổi Profile.
- Full gate hết RAM → chạy tuần tự; NOT VERIFIED nếu vẫn thiếu.

## 9. Open Questions (khuyến nghị in đậm)

1. Module `text` cho Fold (đổi ranh giới module)? **Đồng ý** — cách duy nhất không tạo vòng mà vẫn dùng đúng Fold.
2. Mở rộng CHECK `PROPOSALS.KIND` + `EXTENDED`? **Đồng ý** — cần để đưa thay đổi vào PROPOSALS.
3. Tài liệu thứ hai của ứng viên đã có hồ sơ: các mục extended vào PROPOSALS (như experiences) hay chèn thẳng
   mục chưa trùng? **PROPOSALS** (đúng nguyên tắc hiện có); đổi sau được.
4. Domain sai: bỏ riêng domain, giữ sản phẩm? **Có**.
5. OCR lại chỉ API + runbook, nút UI để phase sau? **Có**.
6. Engine riêng 2.0 (worker v2 ngồi chờ khi config v3 đang active)? **Có**.
7. Năm học vấn tối thiểu 1950 (giống kinh nghiệm)? **Có**; ngày sớm hơn bị bỏ + issue.

---

# CẬP NHẬT sau duyệt (30/11/2026) — thay thế các phần tương ứng ở trên

Chủ dự án duyệt plan kèm 4 điều chỉnh; OQ 1,2,4,5,6,7 theo khuyến nghị; OQ 3 thay bằng chính sách nguồn (U2).

## U1. Khóa chống trùng theo tài liệu (thay §1)
- SKILLS/CERTIFICATES: `UNIQUE NULLS NOT DISTINCT (CANDIDATE_ID, DOCUMENT_ID, NAME_FOLDED) WHERE NOT DELETED`.
- LANGUAGES: `UNIQUE NULLS NOT DISTINCT (CANDIDATE_ID, DOCUMENT_ID, LANGUAGE_KEY) WHERE NOT DELETED`.
- EXPERIENCE_PRODUCTS giữ `(EXPERIENCE_ID, NAME_FOLDED) WHERE NOT DELETED`. EDUCATIONS không unique.
- NULLS NOT DISTINCT (PG17) để các dòng HR thêm tay (DOCUMENT_ID null) cũng không trùng nhau.
- Publish lại 1 tài liệu chỉ thay dòng của tài liệu đó. Không còn gộp khi ghi.

## U2. Chính sách duyệt theo nguồn (thay §4, áp cho kinh nghiệm + 5 mục mới)
- Nguồn: IMPORT nếu document có BATCH_ID hoặc có dòng INGESTION.DISK_IMPORT_FILES; ngược lại UPLOAD.
  Lưu ý: tải nhiều file qua giao diện (`/api/batches`) có BATCH_ID ⇒ IMPORT; chỉ `/api/documents` là UPLOAD.
  Thêm `CandidateDocuments.source(documentId)` (ingestion::candidate-documents).
- Cấu hình `cv.publication.policy.import` (mặc định DIRECT), `cv.publication.policy.upload` (mặc định REVIEW).
- Bảo vệ = STATE≠UNVERIFIED hoặc ORIGIN=USER (kể cả tombstone HR).
- DIRECT: supersede dòng UNVERIFIED/MAPPING của chính tài liệu; chèn mới STATE=UNVERIFIED/ORIGIN=MAPPING;
  bỏ mục giống hệt (giá trị chuẩn hóa) một dòng bảo vệ của tài liệu; không bao giờ CONFIRMED; không proposal,
  kể cả tài liệu thứ hai của ứng viên đã có hồ sơ.
- REVIEW: giữ luật hiện có (initial ⇒ chèn; cùng tài liệu không dòng bảo vệ ⇒ thay; còn lại ⇒ PROPOSALS:
  EXPERIENCE như hiện nay, EXTENDED cho mục mới).
- Cả hai: mục trùng khóa chuẩn hóa với tombstone HR (cùng ứng viên) ⇒ không chèn lại, không proposal,
  đếm `SUPPRESSED_DELETED` (chỉ số đếm trong log publish). Thông tin cá nhân (basic) giữ luật hiện tại.
- Khóa chuẩn hóa: kinh nghiệm = (công ty: COMPANY catalog id hoặc Fold(raw), chức danh: TITLE catalog id hoặc
  Fold(raw), kỳ); skill/cert = NAME_FOLDED; language = LANGUAGE_KEY; education = (SCHOOL_FOLDED, DEGREE_LEVEL,
  MAJOR_FOLDED, kỳ); product = (vị trí, NAME_FOLDED).

## U3. Gộp khi đọc (mới)
- Kinh nghiệm: cùng công ty + chức danh chuẩn hóa VÀ khoảng thời gian chồng lấn (earliest/latest giao nhau),
  khác tài liệu ⇒ 1 nhóm; thiếu kỳ ⇒ không gộp. Đại diện: dòng HR (CONFIRMED/EDITED/USER) → tài liệu mới nhất
  (importedAt, rồi documentId) → id. Trả `sources[{experienceId, documentId, state, origin}]`. DB không đổi.
- Một hàm gộp duy nhất (`ExperienceGroups`, module candidate) dùng cho: Profile, `ExperienceMetrics.totalMonths`
  (vốn đã hợp khoảng), `CatalogLinks.experiences` mà SearchIndexer đọc ⇒ công ty/chức danh hiện tại và
  SEARCH.CANDIDATE_INDEX không cộng trùng mà KHÔNG sửa module search.
- Skills/certs theo NAME_FOLDED, languages theo LANGUAGE_KEY, educations theo khóa ở U2, products theo NAME_FOLDED
  trong nhóm vị trí; cùng thứ tự ưu tiên; trả danh sách nguồn.

## U4. Sản phẩm theo chỉ số vị trí (thay phần worker §2)
- Hợp đồng giữ `extended.products[].experience` = chỉ số trong mảng `experiences` của CÙNG body.
  Lý do không lồng vào experience row: giữ experience rows của engine 2.0 giống hệt 1.0 ⇒ chứng minh
  verifier dùng lại được bằng test so kết quả.
- Worker: sản phẩm sinh từ `experiences[i].products` của output LLM; validate giữ ánh xạ i (thô) → j (mảng gửi đi);
  vị trí i bị lọc/gộp ⇒ bỏ sản phẩm + issue `PRODUCT_UNLINKED`. Không khớp bằng chức danh/công ty.
- Backend: chỉ số ngoài phạm vi/không nguyên ⇒ bỏ sản phẩm + `PRODUCT_EXPERIENCE_UNLINKED`.
- Sản phẩm đi cùng vị trí: chèn thẳng cùng vị trí, hoặc nằm trong DATA proposal của vị trí.

## U5. Không đề xuất trùng
- Chỉ tạo proposal khi nội dung chuẩn hóa khác dữ liệu hiện có (dòng chưa xóa của ứng viên) và khác mọi
  proposal OPEN cùng loại. Áp cho EXPERIENCE (mới), EXTENDED, PERSONAL_INFO (đã có).
- Test: remap v3 hai lần cho CV có dòng HR ⇒ số proposal không tăng ở lần 2.
- Verifier: tách `verifyCore` (personal+experiences+other+issues) dùng chung engine 1.0/2.0; test cùng payload
  (không `extended`) cho kết quả core giống hệt.

## U6. Slice/PR cập nhật (ước lượng dòng code, không tính test)
| # | Branch `agent/pv3-…` | Nội dung | ~dòng |
|---|---|---|---|
| A | a-schema | brief→docs/specs; V18 (U1); module `text`; DomainLabels; docs/db | ~330 (SQL phần lớn là COMMENT) |
| B | b-contract | config v5/engine 2.0, claim/ready theo engine, verifyCore + extended, envelope 4 | ~380 |
| C | c-worker | pull v3, ánh xạ chỉ số vị trí, golden v2 | ~250 |
| D0 | d0-policy | **chính sách nguồn cho KINH NGHIỆM**: source(), properties, DIRECT/REVIEW, tombstone, proposal không trùng | ~330 |
| D1 | d1-merge | `ExperienceGroups` + Profile `sources` + totals + CatalogLinks.experiences | ~250 |
| D2 | d2-store | repository 5 bảng, DegreeLevels/LanguageCodes, Profile.extended đọc + gộp | ~380 |
| D3 | d3-publish | publish extended theo chính sách, sản phẩm theo vị trí, proposal EXTENDED + decide | ~380 |
| E1 | e1-api | API sửa/xác nhận/xóa/thêm tay + domains + history | ~300 |
| E2a | e2a-ui-view | hiển thị mục mới + evidence + nguồn gộp | ~350 |
| E2b | e2b-ui-edit | form sửa/thêm + proposal EXTENDED | ~350 |
| F | f-rerun | OCR lại + remap v3 + runbook | ~250 |
Test mặc định mới (D0, mở rộng ở D3): import tài liệu 1; import tài liệu 2 (chèn thẳng, không proposal, hiển thị
gộp — phần hiển thị ở D1); upload tài liệu 2 (proposal); publish lại tài liệu có dòng HR sửa (không ghi đè).
Slice vượt ~400 dòng khi làm thực tế ⇒ tách tiếp và báo.
