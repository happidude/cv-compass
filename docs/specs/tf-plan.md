# Plan TF — Trường theo Template client + Search

Ngày 10/12/2026 · Mức 3 · Base `develop` @ bbd6f55 · Nguồn: [brief TF](tf-template-fields-brief.md)
(chủ dự án chốt 10/12/2026) + [P-V3 plan](p-v3-plan.md) §U1–U6 (đã duyệt 30/11, còn D2/D3/E1/E2a/E2b/F).
Trạng thái: **ĐÃ DUYỆT** — chủ dự án trả lời "Duyệt plan" ngày 10/12/2026; mọi Open Questions (§10) theo khuyến nghị in đậm. Không dependency mới (link PDF dùng `pdfplumber` đã có trong worker).
Implement: subagent Claude `implementer` → `verifier` (affected) → `reviewer` 1 lượt + 1 delta. Không dùng Codex.

## 0. Hiện trạng đã kiểm lại (khác/bổ sung so với brief)

- **Tỉnh khi lưu không bị gộp.** `PersonalInfoProvinces` (63 tên: 34 hiện hành + 29 tỉnh cũ đã sáp nhập; "Thừa Thiên Huế" là alias của "Huế") trả đúng tên CV ghi;
  `PROFILES.LOCATION_PROVINCE` = tên đó. Việc quy về 34 tỉnh xảy ra ở **index**: `SearchIndexer` gọi
  `SearchIndexRepository.provinceCode(fold(province))` tra `PROVINCE_ALIASES` (30 dòng `OLD_NAME`) → `PROVINCE_CODE`.
  `Provinces.canonical` trả null khi chuỗi chứa 2 tỉnh khác nhau (giữ nguyên tính thận trọng này).
- **Free text search v2** chỉ so `TITLE_FOLDED`/`COMPANY_FOLDED`/tên sản phẩm; **chưa** dùng summary
  (`SEARCH_TEXT` chỉ dùng ở search v1).
- **Bộ lọc giới tính/tỉnh/năm sinh/ngôn ngữ hiện có giữ cả ứng viên "Chưa rõ"** (giá trị null) với nhãn
  `unknown`, xếp sau (`CandidateSearchV2Repository.filter`). Xem OQ 1.
- **Quy tắc "gender không lọc"** không có trong `AGENTS.md`/`AGENT_POLICY.md`/AGENTS component; chỉ còn ở
  prompt llm-worker (`prompts.py`: "display-only, never for filtering or ranking"), `llm-worker/README.md:267`
  và ADR-0001 (đã được ADR-0002 thay cho search v2). ⇒ **Không sửa rules**; chỉ bỏ câu này trong prompt
  phiên bản mới (prompt cũ giữ nguyên byte) và cập nhật README. Không có thay đổi AGENTS/policy trong TF.
- **Summary hiện gộp Objective**: prompt yêu cầu lấy cả "Career Objective/Objective/Mục tiêu nghề nghiệp/
  Định hướng nghề nghiệp" vào summary ⇒ TF phải tách ở prompt mới.
- **Liên hệ**: `contacts.py` regex trên toàn trang; URL regex chỉ bắt `http(s)://`, `www.linkedin.com/`,
  `github.com/`; email/phone trong mục References đang lọt vào `other`/primary.
- **OCR**: `child.py` dùng `pdfplumber` `extract_text`; trang theo `ocr-v2.schema.json`
  (`additionalProperties:false`, không có link). Backend chấp nhận `cv-compass.ocr/1.0|2.0`.
  Claim input LLM = `{pages:[{page, raw_text}]}`, `inputSha256` băm trên đó.
- **Batch API**: providers llm-worker (anthropic/openai/ollama) **không có** Batch API ⇒ rerun dùng
  `MAPPING.REMAP_RUNS` + pull worker hiện có (OQ 10).
- P-V3: V18 đã có 5 bảng; `CatalogLinkRepository`/search v2 đã đọc `LANGUAGES`/`EXPERIENCE_PRODUCTS`;
  chưa có repository ghi/đọc Profile.extended, publish extended, API, UI.

## 1. Quyết định thiết kế cần duyệt

1. **Engine mới `llm-extraction/3.0`** + config `schemaVersion 6` (`mapping/llm-extraction-config-v3.json`,
   revision `llm-extraction-v3-r1`) = config v5 + khối `template`
   `{objective, hometown, references, achievements, salary, links}` mỗi mục `{enabled, maxItems}`
   (mặc định references 10, achievements 50, links 30; objective/hometown/salary không cần maxItems).
   Worker v3 vẫn claim `2.0`, body claim/result giữ nguyên byte; worker TF claim `3.0`. `ready()` đã lọc theo engine.
2. **Envelope kết quả `schemaVersion 5`** (record mới `TemplateMappingResult` = envelope 4 + `template`).
   Record 1–4 không đụng ⇒ digest/payload cũ giữ nguyên. `CK_MAPPING_RESULT_SCHEMA` IN (1..5).
3. **Body result engine 3.0** = 8 khóa của engine 2.0 + `template`. `verifyCore` và `verifyExtended` dùng lại
   **không sửa**; thêm `verifyTemplate`. Test: cùng payload (bỏ `template`) cho kết quả core/extended giống hệt engine 2.0.
4. **Siết (không nới)**: với engine 3.0, email/phone (primary và `other`) có evidence nằm trong span của một
   mục `template.references` ⇒ bỏ khỏi liên hệ ứng viên + issue `CONTACT_IN_REFERENCE`. Áp sau `verifyCore`.
5. **Link do llm-worker trích tất định** (không qua LLM): regex trên text + annotation link từ OCR; gửi trong
   `template.links`, verifier kiểm evidence; Spring chuẩn hóa + phân loại. Engine 3.0 thôi gửi `url` trong `other`.
6. **OCR result `cv-compass.ocr/2.1`**: mỗi trang thêm `links` (bắt buộc, có thể rỗng). File schema/limits mới
   `ocr-v2.1.*` (worker/design + backend resources, byte giống nhau); **không sửa file v2**. Backend chấp nhận 1.0/2.0/2.1.
   `raw_text` không đổi. Claim input engine 3.0 thêm `pages[].links`; engine 1.0/2.0 giữ nguyên byte.
7. **Tỉnh theo tên CV**: bảng mới `CATALOG.PROVINCE_NAMES` (khóa = tên đã fold, seed từ danh sách
   `PersonalInfoProvinces`), index lưu khóa tên cho địa chỉ hiện tại và quê quán. `PROVINCE_ALIASES`/`PROVINCE_CODE`/
   `provinceCode()` giữ nguyên nhưng không dùng cho lọc/hiển thị (OQ 8).
8. **Chuẩn hóa trong Spring, tất định**: `RelationCodes`, `SalaryParser`, `LinkKinds` (+ `UrlNormalizer`), tỉnh
   (`Provinces.canonical` sẵn có) — lớp thuần trong `candidate` (`mapping/api` cho tỉnh), test bảng.
9. **Objective/quê quán/cờ "references on request"** đi vào khối Cơ bản theo luật personal hiện tại
   (patch/proposal PERSONAL_INFO, metadata field có raw + evidence). Mục dạng danh sách (references, achievements,
   salaries, links) theo chính sách nguồn U2/U5 như 5 mục P-V3 (proposal `KIND=EXTENDED`, DATA `{section, items}`).

## 2. Sơ đồ bảng/migration

Cột chung các bảng mới = cột chung V18 (ID, CANDIDATE_ID, EVIDENCE, STATE, ORIGIN, DOCUMENT_ID, RESULT_ID, DELETED,
CREATED_AT/UPDATED_AT, CHECK ORIGIN/MAPPING, `IX_<T>_CANDIDATE_DOCUMENT`). `*_RAW` TEXT NFC có ký tự khác khoảng trắng;
`*_FOLDED` = `Fold.fold(raw)`. COMMENT tiếng Việt; `docs/db/*` sinh lại bằng tbls.

**V21 `candidate_template_fields`** (slice 04):

| Bảng | Cột riêng | Ràng buộc |
|---|---|---|
| `CANDIDATE.REFERENCES` | NAME_RAW/FOLDED, TITLE_RAW/FOLDED, COMPANY_RAW/FOLDED, RELATION_RAW, RELATION_CODE varchar(16), EMAIL varchar(255), PHONE varchar(50) | ít nhất một trong name/title/company/email/phone; `(RELATION_RAW IS NULL) = (RELATION_CODE IS NULL)`; CODE IN (bảng §4.1); index gin trgm `TITLE_FOLDED WHERE NOT DELETED`; không unique (gộp khi đọc theo (NAME_FOLDED, TITLE_FOLDED, COMPANY_FOLDED)) |
| `CANDIDATE.ACHIEVEMENTS` | KIND (ACHIEVEMENT/TRAINING), NAME_RAW/FOLDED NOT NULL, ORGANIZATION_RAW, YEAR smallint 1950..2100 | `UNIQUE NULLS NOT DISTINCT (CANDIDATE_ID, DOCUMENT_ID, KIND, NAME_FOLDED) WHERE NOT DELETED` |
| `CANDIDATE.SALARIES` | KIND (CURRENT/EXPECTED), RAW text NOT NULL, MIN_AMOUNT/MAX_AMOUNT numeric(18,2) ≥0, CURRENCY char(3) `^[A-Z]{3}$`, PERIOD (MONTH/YEAR/HOUR), TAX_BASIS (GROSS/NET), NEGOTIABLE boolean NOT NULL DEFAULT false | MIN ≤ MAX khi cả hai có; `UNIQUE NULLS NOT DISTINCT (CANDIDATE_ID, DOCUMENT_ID, KIND) WHERE NOT DELETED` |
| `CANDIDATE.LINKS` | URL_RAW text NOT NULL, URL_NORMALIZED text NOT NULL (≤2048), KIND (LINKEDIN/GITHUB/FACEBOOK/PORTFOLIO/OTHER), SOURCE varchar(12) NULL (TEXT/ANNOTATION; null khi ORIGIN=USER) | `UNIQUE NULLS NOT DISTINCT (CANDIDATE_ID, DOCUMENT_ID, URL_NORMALIZED) WHERE NOT DELETED` |

Cũng trong V21: `PROFILES` thêm `HOMETOWN_PROVINCE varchar(64)` (tên tỉnh như CV ghi, như `LOCATION_PROVINCE`),
`REFERENCES_ON_REQUEST boolean NOT NULL DEFAULT false`; `MAPPING.RESULTS` CHECK schema IN (1..5).
Objective/quê quán nằm trong `PROFILES.BASIC` (`objective`, `hometown` = nguyên văn) + metadata field như summary/location.
Evidence link annotation: `{"url": {"extractionId","page","source":"ANNOTATION","index","text"}}`; nguồn text như V18.

**V22 `search_province_names`** (slice 12): `CATALOG.PROVINCE_NAMES (NAME_FOLDED PK, NAME, STATUS IN (CURRENT, FORMER),
CURRENT_CODE FK PROVINCES NULL)` seed 63 tên (34 CURRENT = tên trùng 34 tỉnh hiện hành, 29 FORMER); test Java ↔ DB.
`SEARCH.CANDIDATE_INDEX` thêm `LOCATION_PROVINCE_KEY`, `HOMETOWN_PROVINCE_KEY` (FK PROVINCE_NAMES) + index.

**V23 `search_about_text`** (slice 13): `CANDIDATE_INDEX.ABOUT_FOLDED text` (fold(summary + "\n" + objective)) + gin trgm.

## 3. Hợp đồng mới

### 3.1 OCR 2.1 (worker → backend)

Trang thêm `"links": [{"uri": "https://example.invalid/u/an-nguyen", "text": "Hồ sơ trực tuyến"}]`:
`uri` = URI annotation nguyên văn (≤2048), `text` = chữ trong khung annotation (`page.crop(bbox).extract_text()`,
≤500, null nếu rỗng). Lấy từ `pdfplumber` `page.hyperlinks` trong child (vẫn offline). Tối đa 200/trang, vượt ⇒ cắt +
warning mới `LINKS_TRUNCATED`. Trang `ocr` (ảnh) vẫn có annotation của PDF. Worker giữ nguyên mọi URI (kể cả
`mailto:`/`tel:`); lọc ở bước sau. Không log URI.

### 3.2 LLM (prompt TF, `extraction='tf'`, version hậu tố `-x4`)

Schema whole-mode = schema v3 + các khóa (chuỗi rỗng "" khi thiếu, như v3):
```json
"objective": [{"quoteStart": "Mong muốn trở thành", "quoteEnd": "trong 3 năm tới"}],
"hometown": {"value": "Xã Hư Cấu, tỉnh Bình Dương", "quote": "Quê quán: Xã Hư Cấu, tỉnh Bình Dương"},
"references": [{"name": "Trần Văn Mẫu", "title": "Trưởng phòng Kỹ thuật", "company": "Công ty Giả Lập",
  "relation": "Quản lý trực tiếp", "quote": "Trần Văn Mẫu – Trưởng phòng Kỹ thuật, Công ty Giả Lập (Quản lý trực tiếp) ĐT: 0900 000 000"}],
"referencesOnRequest": {"quote": "References available upon request"},
"achievements": [{"kind": "ACHIEVEMENT", "name": "Nhân viên xuất sắc", "organization": "Công ty Giả Lập", "year": "2022", "quote": "..."}],
"salary": {"current": {"value": "15-18 triệu/tháng (net)", "quote": "..."}, "expected": {"value": "Thỏa thuận", "quote": "..."}}
```
Quy tắc prompt (mọi ví dụ tự bịa, đánh dấu "fictional"):
- Summary chỉ còn Summary/Profile/Tóm tắt/Giới thiệu bản thân; **Objective/Career Objective/Mục tiêu nghề nghiệp/
  Định hướng nghề nghiệp → `objective`** (cùng cơ chế nhiều đoạn, ≤8 đoạn, ≤6000 ký tự).
- Hometown: nhãn Quê quán/Nguyên quán/Quê/Hometown/Native place/**Nơi sinh/Place of birth**; copy nguyên văn, không suy từ địa chỉ.
- References: chỉ người cụ thể trong mục References/Người tham chiếu/Người giới thiệu; relation chỉ khi CV ghi rõ,
  không suy từ chức danh; email/phone **không** do LLM trả (worker gán tất định, §3.3). Không có người cụ thể ⇒
  `references: []` + `referencesOnRequest`.
- Achievements: ACHIEVEMENT từ mục Thành tích/Giải thưởng/Awards/Honors; TRAINING từ mục Đào tạo/Khóa học/
  Training/Courses (ranh giới với certificates: OQ 4). Năm chỉ khi có 4 chữ số tường minh.
- Salary: chỉ khi CV ghi rõ lương hiện tại/mong muốn; copy nguyên văn, không quy đổi.
- Bỏ câu "Gender is display-only, never for filtering or ranking" ở prompt TF (prompt cũ giữ nguyên).
Test khóa sha256 prompt: thêm hash TF mới, hash cũ không đổi.

### 3.3 Body result engine 3.0 (worker → backend)

```json
"template": {
  "objective": {"value": "...", "evidence": [{"page":1,"start":10,"end":60,"text":"..."}]},
  "hometown": {"value": "Xã Hư Cấu, tỉnh Bình Dương", "evidence": {"page":1,"start":80,"end":106,"text":"..."}},
  "references": [{"name":"Trần Văn Mẫu","title":"Trưởng phòng Kỹ thuật","company":"Công ty Giả Lập",
    "relation":"Quản lý trực tiếp","email":null,"phone":"0900 000 000",
    "span": {"page":2,"start":300,"end":395,"text":"..."}, "evidence": {"name":{...},"title":{...},"company":{...},"relation":{...},"phone":{...}}}],
  "referencesOnRequest": {"evidence": {...}} | null,
  "achievements": [{"kind":"TRAINING","name":"...","organization":null,"year":"2021","evidence":{...}}],
  "salary": {"current": {"value":"...","evidence":{...}} | null, "expected": null},
  "links": [{"url":"https://example.invalid/u/an-nguyen","source":"TEXT","evidence":{"page":1,"start":5,"end":38,"text":"..."}},
            {"url":"https://example.invalid/p/demo","source":"ANNOTATION","evidence":{"page":1,"index":0}}]
}
```
Worker: liên hệ (email/phone) có span nằm trong `span` của một reference ⇒ gán cho reference đó (đầu tiên mỗi loại),
không vào `personal`/`other`. Link: regex mở rộng (scheme http/https, `www.`, host phổ biến không scheme như
`linkedin.com/…`, `github.com/…`, `facebook.com/…`, `behance.net/…`) + annotation `pages[].links`; bỏ `mailto:`/`tel:`/
scheme khác http(s); trùng URL (so thô sau trim) ⇒ giữ nguồn TEXT trước. Không log giá trị.

Verifier (`verifyTemplate`, dùng `evidence()`/`whitespace()` sẵn có, không nới):
- objective: như summary (≤8 span, theo thứ tự, gộp khoảng trắng = value, ≤6000). hometown/salary/name/title/company/
  relation/organization: value = evidence sau gộp khoảng trắng. year `YYYY` 1950..2100. kind ∈ {ACHIEVEMENT,TRAINING}.
- reference email/phone: evidence nằm trong `span`, value khớp `PersonalInfoValidation` email/phone; sai ⇒ bỏ trường + issue.
- link TEXT: evidence đúng offset, url = evidence text (sau trim dấu câu cuối). link ANNOTATION: (page,index) tồn tại
  trong claim input và url = uri đó. Scheme ngoài http(s) ⇒ bỏ + `LINK_INVALID`.
- **Lỗi cấu trúc** (sai kiểu/khóa, mảng > trần cứng 300) ⇒ 422 cả kết quả. **Lỗi giá trị** ⇒ bỏ mục/trường + issue:
  `TEMPLATE_EVIDENCE_INVALID`, `TEMPLATE_VALUE_INVALID`, `TEMPLATE_TRUNCATED`, `LINK_INVALID`, `CONTACT_IN_REFERENCE`,
  `FIELD_DISABLED` (thêm vào `SERVER_ISSUE_CODES`). Issue field: `objective|hometown|references|achievements|salary|links`.
- Envelope 5 `template` giữ giá trị nguyên văn + evidence; RELATION_CODE/lương chuẩn hóa/KIND link/tỉnh tính lúc publish.
- Tài liệu: `docs/contracts/llm-remote-template.md`, cập nhật `docs/contracts/README.md`.

## 4. Bảng tra tất định (Spring, so trên `Fold.fold`, khớp theo từ)

### 4.1 `RelationCodes` (RELATION_RAW → mã; ưu tiên từ trên xuống, cụm dài trước)
| Mã | Mẫu (đã fold) |
|---|---|
| DIRECT_MANAGER | quan ly truc tiep, sep truc tiep, cap tren truc tiep, direct manager, line manager, direct supervisor, reporting manager |
| MANAGER | quan ly, cap tren, sep, manager, supervisor, boss, former manager |
| SUBORDINATE | cap duoi, nhan vien cap duoi, subordinate, direct report |
| COLLEAGUE | dong nghiep, colleague, co-worker, coworker, peer, teammate |
| CLIENT | khach hang, client, customer |
| PARTNER | doi tac, partner |
| TEACHER | giang vien, giao vien, thay giao, co giao, giang vien huong dan, teacher, lecturer, professor, academic advisor |
| FRIEND | ban be, ban, friend |
| OTHER | RELATION_RAW có giá trị nhưng không khớp, hoặc khớp ≥2 mã không lồng nhau |
RELATION_RAW null ⇒ RELATION_CODE null (không suy từ chức danh).

### 4.2 `SalaryParser` (RAW → min/max/currency/period/taxBasis/negotiable)
| Thành phần | Quy tắc |
|---|---|
| Thỏa thuận | thoa thuan, thuong luong, negotiable, deal ⇒ NEGOTIABLE=true (có thể kèm số) |
| Đơn vị | trieu/tr/m/million/mil ×1.000.000; nghin/ngan/k ×1.000; ty/ti/billion/bn ×1.000.000.000 |
| Số | `.` hoặc `,` theo sau đúng 3 chữ số = phân tách nghìn; `,`/`.` theo sau 1–2 chữ số khi có đơn vị = thập phân ("1,5 triệu") |
| Tiền tệ | vnd/vnđ/đ/dong/đồng/"triệu" không ký hiệu khác ⇒ VND; $/usd/đô ⇒ USD; €/eur ⇒ EUR; jpy/yen/円 ⇒ JPY; sgd ⇒ SGD; ¥ (JPY/CNY nhập nhằng) ⇒ null |
| Khoảng | "a-b", "a ~ b", "từ a đến b", "a to b" ⇒ min=a,max=b (đơn vị/tiền tệ dùng chung); "trên/từ/tối thiểu/from/at least/≥ a" ⇒ min; "tối đa/dưới/up to/≤ a" ⇒ max; một số ⇒ min=max |
| Kỳ | /thang, thang, month, monthly, /th ⇒ MONTH; /nam, nam, year, annual, yearly, /yr ⇒ YEAR; /gio, gio, hour, hourly, /h ⇒ HOUR; không ghi ⇒ null |
| Gross/Net | gross ⇒ GROSS; net, thuc nhan, thuc linh ⇒ NET; không ghi ⇒ null |
Thành phần không chắc (số nhập nhằng, nhiều tiền tệ, min>max) ⇒ để null phần đó, giữ RAW, issue `SALARY_UNPARSED`
trong EXTENSIONS.issues (HR thấy); không đoán, không quy đổi tỷ giá. Ví dụ test tự bịa ("15-18tr net/tháng",
"$1,200/month gross", "Thỏa thuận", "1,5 tỷ/năm", "trên 20 triệu").

### 4.3 `LinkKinds` + `UrlNormalizer`
Chuẩn hóa: trim dấu câu cuối; thêm `https://` nếu thiếu scheme; scheme/host chữ thường, bỏ `www.`/`m.`/`mobile.`,
bỏ port mặc định và `#fragment`, bỏ `/` cuối; giữ path/query (IDN giữ nguyên). Phân loại theo host:
| KIND | Host |
|---|---|
| LINKEDIN | linkedin.com, *.linkedin.com, lnkd.in |
| GITHUB | github.com, gist.github.com |
| FACEBOOK | facebook.com, fb.com, fb.me |
| PORTFOLIO | *.github.io, behance.net, dribbble.com, about.me, *.notion.site, sites.google.com, *.wixsite.com, *.carrd.co |
| OTHER | còn lại |

### 4.4 Tỉnh
`Provinces.canonical(raw)` sẵn có cho địa chỉ hiện tại và quê quán ⇒ tên như CV ghi (cũ hoặc mới), không gộp.
Dropdown = `PROVINCE_NAMES` (34 hiện hành + 29 tỉnh cũ đã sáp nhập, tổng 63 tên, tên trùng hiện 1 lần; "Thừa Thiên Huế"/"Huế": OQ 7).
Khớp đúng khóa tên (chọn "Hồ Chí Minh" không gồm "Bình Dương"). Dữ liệu cũ: rebuild tính lại từ nguyên văn
(`metadata.fields.location.raw`, fallback `BASIC.location`; quê quán từ `BASIC.hometown`) — không gọi LLM.

## 5. Publish (slice 11, theo U2/U5)

- Cùng giao dịch `PublicationService.publish`; nguồn IMPORT/UPLOAD ⇒ DIRECT/REVIEW như kinh nghiệm/P-V3.
- objective/hometown: luật personal hiện có (patch, proposal PERSONAL_INFO, metadata). `HOMETOWN_PROVINCE` cập nhật
  qua `CatalogLinks.metrics` như `LOCATION_PROVINCE`. `REFERENCES_ON_REQUEST` = true khi có evidence, HR sửa được.
- references/achievements/salaries/links: như 5 mục P-V3 (supersede dòng UNVERIFIED/MAPPING của chính tài liệu,
  bảo vệ dòng HR/tombstone, proposal `EXTENDED` với `section` mới, không proposal trùng). Khóa chuẩn hóa:
  reference = (NAME_FOLDED, TITLE_FOLDED, COMPANY_FOLDED); achievement = (KIND, NAME_FOLDED); salary = KIND;
  link = URL_NORMALIZED.
- Gộp khi đọc (U3): salary theo KIND — đại diện dòng HR → tài liệu mới nhất; link theo URL_NORMALIZED; trả `sources`.
- Log/issue chỉ mã + số đếm; không log tên/email/điện thoại người tham chiếu, URL, lương.

## 6. Search (slice 12–13)

- **Ô từ khóa (freeText)**: điểm mỗi từ khóa = `GREATEST(own, about × aboutWeight, ref × referenceWeight)` với
  own = khớp chức danh/công ty/sản phẩm hiện có; about = `word_similarity(q, ABOUT_FOLDED)`; ref =
  `max word_similarity(q, REFERENCES.TITLE_FOLDED)` của ứng viên. Điều kiện ≥ `freeThreshold` như cũ.
  Seed thêm ứng viên khớp about/ref (qua index trgm). Cấu hình `cv.search.v2.about-weight` (0.8), `reference-weight` (0.5).
- **Người tham chiếu xếp THẤP hơn**: ứng viên mà mọi từ khóa chỉ khớp qua reference có `via_reference=true`;
  `ORDER BY rank, via_reference, score DESC, id` (cursor mở rộng tương ứng). Match `kind=REFERENCE`, nhãn
  "Khớp qua người tham chiếu" (value = chức danh người tham chiếu).
- **Đoạn khớp summary/objective**: match `criterion=FREE_TEXT, kind=SUMMARY|OBJECTIVE`, value = đoạn ≤160 ký tự quanh
  vị trí khớp (tính trong Java từ văn bản đã lưu, căn theo ranh giới từ). Chỉ trả cho người dùng có quyền xem hồ sơ; không log.
- **Tỉnh**: `filters.provinces` = khóa `PROVINCE_NAMES`; khớp `HOMETOWN_PROVINCE_KEY` HOẶC `LOCATION_PROVINCE_KEY`;
  khớp quê quán cộng `hometownBonus` (0.05, cấu hình) vào score (OQ 5). Chưa rõ (cả hai null) giữ hành vi unknown hiện có.
  `Province` trong kết quả thêm `source: HOMETOWN|LOCATION`. `/options` trả danh sách nhóm hiện hành/cũ.
- **Giới tính**: giữ bộ lọc; không chọn ⇒ không ảnh hưởng score/rank (đã đúng). Hành vi Chưa rõ: OQ 1.
- Đo: chạy lại bench search v2 hiện có (`docs/search/…`) do chủ dự án; agent chỉ nhận số tổng hợp, chỉ số hiện có
  không được giảm.

## 7. API và màn hình

- `GET /api/candidates/{id}`: Profile thêm `extended` (P-V3) và `template {references[], referencesOnRequest,
  achievements[], salaries{current, expected}, links[]}`; `basic` có `objective`, `hometown`, `hometownProvince`.
- `POST /api/candidates/{id}/extended/{section}` (P-V3 E1) mở rộng section `references|achievements|salaries|links`
  (`SAVE|CONFIRM|DELETE`, optimistic version, 409 `DUPLICATE_VALUE`); SAVE salary chạy lại `SalaryParser` trên RAW
  (HR được sửa phần chuẩn hóa — ghi đè tay đánh dấu EDITED); link chạy lại `UrlNormalizer`/`LinkKinds`.
  HISTORY `SAVE_REFERENCE`… Cờ references-on-request qua basic edit.
- **UI hồ sơ** (theo `frontend/DESIGN.md`/`PRODUCT.md` + Impeccable, mỗi nhóm 1 khối, đúng thứ tự):
  1 Cơ bản (họ tên, ngày sinh, giới tính, email, điện thoại, địa chỉ hiện tại + tỉnh, quê quán + tỉnh, link bấm được
  có nhãn loại, summary, objective) → 2 Skills → 3 Kinh nghiệm (mỗi vị trí: sản phẩm/domain, ngành công ty) →
  4 Giáo dục (trường/chuyên ngành, chứng chỉ, ngoại ngữ) → 5 Achievements & Training → 6 References (+ cờ
  "Cung cấp khi được yêu cầu") → 7 Lương (nguyên văn + chuẩn hóa, cảnh báo khi chưa chuẩn hóa được).
  Mỗi giá trị: chip evidence mở SourcePane (link annotation: mở trang), badge trạng thái, Xác nhận/Sửa/Xóa/Thêm.
  Link mở tab mới `rel="noopener noreferrer"`, chỉ http(s).
- **UI search**: làm lại theo Impeccable (bố cục 2 cột lọc/kết quả, padding đủ, phân cấp rõ); thẻ kết quả hiện lý do
  khớp (chip theo tiêu chí, nhãn "Khớp qua người tham chiếu", đoạn summary/objective khớp có tô đậm), tỉnh + nguồn
  (Quê quán/Hiện tại). Dropdown tỉnh một ô chọn nhiều, nhóm "Tỉnh hiện hành"/"Tỉnh cũ (trước sáp nhập)", có tìm.
  Không thêm thư viện.

## 8. Slice / PR (xếp chồng, Draft PR, ≤ ~400 dòng code không tính test)

| # | Branch `agent/tf-…` | Base | Nội dung | Check affected | ~dòng |
|---|---|---|---|---|---|
| 01 | `01-pv3-store` | develop | P-V3 D2: repository 5 bảng, DegreeLevels/LanguageCodes, Profile.extended đọc + gộp U3 | Gradle candidate repository/profile tests | 380 |
| 02 | `02-pv3-publish` | 01 | P-V3 D3: publish extended theo U2/U5, sản phẩm theo vị trí, proposal EXTENDED + decide | Gradle publication/review tests | 380 |
| 03 | `03-pv3-api` | 02 | P-V3 E1: API sửa/xác nhận/xóa/thêm tay + domains + history | Gradle controller/service tests | 300 |
| 04 | `04-schema` | 03 | V21; RelationCodes, LinkKinds, UrlNormalizer + test; docs/db | Gradle migration/lookup tests; tbls diff | 330 |
| 05 | `05-salary` | 04 | SalaryParser thuần + test bảng | Gradle SalaryParser tests | 220 |
| 06 | `06-ocr-backend` | 05 | OCR 2.1 schema/limits (backend), validator nhận 2.1, `OcrExtractionReader` có links, claim input links cho engine 3.0 | Gradle ingestion OCR + mapping remote tests | 220 |
| 07 | `07-contract` | 06 | Config v6/engine 3.0, `verifyTemplate`, CONTACT_IN_REFERENCE, envelope 5, CompletedMappings đọc 5, docs/contracts | Gradle verifier/remote/MappingVersions tests | 400 |
| 08 | `08-llm-prompt` | 07 | llm-worker schema/prompt TF, parse/validate template, hash prompt mới | WSL py3.14 unittest + ruff | 350 |
| 09 | `09-llm-pull` | 08 | pull claim 3.0, contacts loại reference + gán email/phone, links text+annotation, compact `template`, golden 1.0/2.0 | WSL py3.14 unittest + ruff | 300 |
| 10 | `10-ocr-links` | 09 | worker child đọc hyperlinks → OCR 2.1 (worker/design schema giống backend) | worker unittest (WSL) + ruff | 150 |
| 11 | `11-publish` | 10 | publish template (personal mới + 4 bảng), chuẩn hóa, proposal, Profile.template đọc + gộp | Gradle publication tests | 400 |
| 12 | `12-province` | 11 | V22 PROVINCE_NAMES, HOMETOWN_PROVINCE, index khóa tên, ngưng dùng PROVINCE_CODE, options, rebuild tính lại | Gradle search index/options tests | 300 |
| 13 | `13-search` | 12 | V23 ABOUT_FOLDED, freeText about/reference, via_reference, snippet, hometown bonus | Gradle search v2 repository/service tests | 400 |
| 14 | `14-api` | 13 | API sections mới + cờ + history | Gradle controller/service tests | 300 |
| 15 | `15-ui-profile-view` | 14 | 7 khối hồ sơ + evidence (gồm E2a P-V3) + mocks | prettier, vitest affected, lint, typecheck | 400 |
| 16 | `16-ui-profile-edit` | 15 | form sửa/thêm + proposal EXTENDED/template (gồm E2b) | như 15 | 400 |
| 17 | `17-ui-search` | 16 | làm lại search v2 UI + lý do khớp + dropdown tỉnh | như 15 | 400 |
| 18 | `18-rerun` | 17 | P-V3 F OCR lại (admin) + remap engine 3.0 + runbook `docs/llm/tf-runbook.md` | Gradle ingestion/remap tests | 280 |

Mỗi slice: implementer (brief ≤15 dòng) → verifier affected → reviewer 1 lượt + 1 delta; tester riêng cho 07
(hợp đồng) và 04/12 (migration). Full gate `scripts/full-gate.ps1` một lần trên 18 (chạy tuần tự, thiếu RAM ⇒
NOT VERIFIED). Slice thực tế vượt ~400 dòng ⇒ tách tiếp và báo. Thứ tự deploy (runbook): backend 06–07 trước worker
08–10; rerun: OCR lại toàn bộ (để có link nhúng) → remap engine 3.0 → rebuild search. Chủ dự án chạy rerun và bench.

## 9. Rủi ro và cách kiểm

- Digest/payload cũ đổi → test digest envelope 1–4 với fixture cũ; golden body claim/result worker engine 1.0/2.0;
  claim input engine 1.0/2.0 không có `links` (so byte).
- Nới verifier → reviewer đối chiếu: `verifyCore`/`verifyExtended` không đổi; test âm template (lệch offset, value≠evidence,
  annotation index sai, scheme lạ, năm sai, kind lạ, vượt trần) ⇒ bỏ + issue; cấu trúc sai ⇒ 422.
- Email/phone người tham chiếu lọt vào liên hệ ứng viên → worker gán theo span + verifier chặn; còn rủi ro khi LLM bỏ sót
  cả mục References (ghi Follow-up, đo trong bench: số liên hệ nằm sau tiêu đề References).
- Tách objective làm giảm điểm summary/vị trí → bench do chủ dự án chạy trước khi bật engine 3.0; không giảm chỉ số
  hiện có (vị trí 0,93/0,96…); giảm ⇒ dừng, không bật.
- Training trùng certificates → quy tắc theo tiêu đề mục (OQ 4) + đo trùng trong bench.
- Lương chuẩn hóa sai → bảng test rộng, mọi nhập nhằng ⇒ null + issue (ưu tiên trống hơn sai).
- URL độc hại (javascript:, data:) → chỉ http(s) ở verifier, publish và UI; `rel=noopener noreferrer`.
- PII người thứ ba → không log; snippet/giá trị chỉ qua API có quyền; fixture tự bịa; reviewer kiểm log/allowlist.
- Đổi tỉnh làm thay đổi kết quả lọc hiện có (tỉnh cũ không còn ra khi chọn tỉnh mới) → đúng yêu cầu; ghi trong runbook,
  rebuild index sau deploy.
- Hiệu năng free text trên ABOUT_FOLDED/REFERENCES → index trgm + seed; đo trên bench search.
- OCR 2.1 trước khi backend nhận → thứ tự deploy; backend 2.1 phải lên trước worker 10.
- Full gate thiếu RAM → chạy tuần tự từng phần; NOT VERIFIED nếu vẫn thiếu.

## 10. Open Questions (khuyến nghị in đậm)

1. **Giới tính "Chưa rõ"**: brief hiểu "chọn Nữ ⇒ chỉ hiện nữ"; hiện tại chọn Nữ ⇒ nữ + ứng viên chưa rõ giới tính
   (gắn nhãn "Chưa rõ", xếp sau). Chọn? **Giữ hành vi hiện có** (nhiều CV không ghi giới tính; loại hẳn sẽ mất ứng viên;
   nhãn đã tách rõ). Nếu muốn "chỉ nữ" thì đổi riêng bộ lọc giới tính.
2. Engine riêng `3.0` + config v6 + envelope 5 thay vì mở rộng 2.0? **Đồng ý** (giữ byte/digest cũ, worker v3 không nhận nhầm).
3. Link nhúng cần OCR lại toàn bộ CV (OCR 2.1) trước remap? **Có** — không OCR lại thì chỉ có link dạng chữ.
4. Ranh giới Training ↔ certificates (P-V3 đang cho "khóa ngắn hạn/training" vào certificates)? **Theo tiêu đề mục**:
   mục Đào tạo/Khóa học/Training ⇒ TRAINING; mục Chứng chỉ/Certificates ⇒ certificates; không nhân đôi.
5. "Khớp quê quán xếp cao hơn": **cộng `hometownBonus` 0.05 vào score** (cấu hình) — không lấn khớp vị trí mạnh hơn;
   thay thế: xếp tầng tuyệt đối (quê quán luôn trước).
6. Trọng số summary/objective trong ô từ khóa: **0.8** (khớp chức danh/công ty của chính ứng viên vẫn nhỉnh hơn ở cùng
   độ tương tự); người tham chiếu 0.5 + luôn xếp sau.
7. "Thừa Thiên Huế" và "Huế" (đổi tên, không sáp nhập): **1 mục "Huế" khớp cả hai tên**.
8. Cột `PROVINCE_CODE` (quy đổi 34 tỉnh): **giữ ghi nhưng không dùng cho lọc/hiển thị** (dễ bật lại, không mất dữ liệu).
9. Kỳ lương không ghi: **để null + issue** (không mặc định MONTH).
10. Batch API: providers hiện không có ⇒ rerun bằng `REMAP_RUNS` + pull worker. **Không làm Batch API trong TF**
    (hạ tầng/provider mới cần duyệt riêng); ghi Follow-up.
11. Lưu cờ "References available upon request" ở cột `PROFILES.REFERENCES_ON_REQUEST` + evidence trong metadata? **Có**.
12. Slice 15–17 (UI) dùng skill Impeccable trong phiên implementer, không thêm thư viện. **Có**.
