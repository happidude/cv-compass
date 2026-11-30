# Brief phase V3 — Lưu dữ liệu trích xuất v3 có cấu trúc (backend + llm-worker pull + UI xem/sửa) + chạy lại OCR/mapping

Ngày: 30/11/2026. Chủ dự án đã merge E12 → E12.2 (#113–#117) vào `develop` @ 17f0306.
Mức 3 — đổi schema DB, hợp đồng worker↔backend, dữ liệu cá nhân. Primary viết plan và DỪNG chờ duyệt.

## Bối cảnh
- llm-worker đã trích được v3 (`CVC_LLM_EXTRACTION=v3`, GPT-6 Luna low), gồm:
  - kinh nghiệm: mỗi vị trí có `products[{name, client, domain}]`;
  - `skills`, `education[{school, degree, major, start, end}]`, `languages[{language, level}]`, `certificates[{name, issuer, year}]`.
  - Mọi giá trị nguyên văn có evidence. `domain` là nhãn trong bảng domain v0 hoặc `Khác: <nhãn>`.
- Kết quả bench (20 CV): vị trí 0,93/0,96; kỹ năng 0,69/0,97; ngoại ngữ 0,91/1,00; chứng chỉ 0,78/0,94; học vấn 0,54/0,82; sản phẩm 0,39/0,67.
- Hiện `pull` từ chối v3 (`EXTRACTION_V3_NOT_SUPPORTED_BY_BACKEND`) vì backend chưa có chỗ lưu.
- Backend đã có:
  - các bảng `CANDIDATE.PROFILES`, `CANDIDATE.EXPERIENCES` (mỗi dòng = 1 vị trí, có STATE/ORIGIN, DOCUMENT_ID/RESULT_ID), `PROPOSALS`, `HISTORY`;
  - `CATALOG` (công ty/chức danh + alias + hàng đợi chuẩn hóa AI), `TAXONOMY_CODES`;
  - `SEARCH.CANDIDATE_INDEX`;
  - `MAPPING.REMAP_RUNS` (chạy lại mapping theo phạm vi);
  - helper `catalog/Fold` (NFC → bỏ dấu → chữ thường → gộp khoảng trắng).
- Search engine sẽ được thiết kế ở phiên riêng sau phase này. Phase này KHÔNG làm truy vấn/xếp hạng, nhưng dữ liệu phải sẵn sàng cho search:
  - có cột chuẩn hóa;
  - có mã phân loại;
  - có liên kết vị trí ↔ sản phẩm;
  - có nguồn gốc/evidence;
  - có trạng thái HR.

## Mục tiêu / acceptance
1. **Hợp đồng v3, làm backend trước rồi tới worker** (bài học cũ: đổi output worker phải đối chiếu `MappingRemoteVerifier`):
   - Backend nhận thêm khối `extended` trong kết quả remote khi cấu hình mapping bật v3. Dùng revision/definition mới; kết quả lưu `MAPPING.RESULTS` với SCHEMA_VERSION mới. Payload cũ (1–3) giữ nguyên, digest không đổi.
   - Verifier kiểm từng giá trị nguyên văn của trường mới bằng ĐÚNG quy tắc evidence hiện có, KHÔNG nới:
     - `evidence.text` = raw text theo offset code point;
     - `value` = evidence (bỏ qua khác biệt khoảng trắng).
   - `domain` phải thuộc bảng domain hoặc đúng dạng `Khác: <nhãn ngắn>`.
   - Ngày học vấn theo quy tắc ngày hiện có. Có giới hạn số mục cho từng loại.
   - Sai → loại mục đó + issue có mã. Chỉ lỗi cấu trúc mới làm hỏng cả kết quả.
   - llm-worker `pull`: bỏ chặn v3, gửi `extended` đúng hợp đồng. v2 gửi y như cũ.
2. **Bảng có cấu trúc** (Flyway migration mới, KHÔNG sửa migration cũ; schema `CANDIDATE`; có COMMENT tiếng Việt cho bảng/cột như các migration gần đây; mỗi bảng thêm file `docs/db/<SCHEMA>.<TABLE>.md`):
   - `EXPERIENCE_PRODUCTS`:
     - liên kết `EXPERIENCE_ID` (vị trí) + `CANDIDATE_ID`;
     - `NAME_RAW`, `NAME_FOLDED`, `CLIENT_RAW`, `CLIENT_FOLDED`, `DOMAIN_CODE`, `DOMAIN_OTHER_LABEL`.
   - `SKILLS`: `NAME_RAW`, `NAME_FOLDED`.
   - `EDUCATIONS`:
     - `SCHOOL_RAW`, `SCHOOL_FOLDED`, `DEGREE_RAW`, `DEGREE_LEVEL` (mã), `MAJOR_RAW`, `MAJOR_FOLDED`;
     - ngày bắt đầu/kết thúc + độ chính xác như EXPERIENCES.
   - `LANGUAGES`: `LANGUAGE_RAW`, `LANGUAGE_CODE` (ISO 639-1 khi nhận ra, không nhận ra → null), `LEVEL_RAW`.
   - `CERTIFICATES`: `NAME_RAW`, `NAME_FOLDED`, `ISSUER_RAW`, `YEAR`.
   - Cột chung mọi bảng (giống EXPERIENCES):
     - `EVIDENCE` (jsonb: page/start/end/text theo từng trường);
     - `STATE` (UNVERIFIED/CONFIRMED/EDITED), `ORIGIN` (MAPPING/USER);
     - `DOCUMENT_ID`, `RESULT_ID`, `DELETED`, thời gian tạo/sửa.
   - Chuẩn hóa khi ghi:
     - mọi chuỗi lưu NFC;
     - `*_FOLDED` dùng đúng `Fold.fold`;
     - `DEGREE_LEVEL` và `LANGUAGE_CODE` suy TẤT ĐỊNH bằng bảng tra trong code, không dùng LLM. Gợi ý mã bậc: VOCATIONAL, COLLEGE, ASSOCIATE, BACHELOR, ENGINEER, MASTER, MBA, DOCTOR, OTHER.
   - Bảng domain: thêm loại `DOMAIN` vào `CATALOG.TAXONOMY_CODES` (sửa CHECK bằng migration mới) và seed các nhãn domain v0 với mã ổn định. `Khác: …` → `DOMAIN_CODE='OTHER'` + `DOMAIN_OTHER_LABEL`.
   - Index: chỉ khóa ngoại/CANDIDATE_ID và khóa chống trùng hợp lý. Ví dụ không trùng (CANDIDATE_ID, NAME_FOLDED) cho skill đang hoạt động. Index phục vụ tìm kiếm (trigram/gin…) để phiên search quyết định.
3. **Publication (đưa kết quả mapping vào hồ sơ)** theo đúng nguyên tắc đang có của experiences:
   - Lần publish mới thay các dòng UNVERIFIED/MAPPING của tài liệu đó.
   - Dòng HR đã CONFIRMED/EDITED hoặc ORIGIN=USER KHÔNG bị ghi đè; thay đổi từ mapping mới đi vào PROPOSALS.
   - Ghi HISTORY.
   - Sản phẩm phải gắn đúng vị trí (EXPERIENCE) tương ứng; không gắn được → bỏ + issue có mã, không gắn bừa.
   - Gộp trùng trong cùng ứng viên theo `*_FOLDED` (skill, chứng chỉ, ngôn ngữ); giữ evidence đầu tiên.
4. **Quản lý dữ liệu (UI + API)**:
   - Trang chi tiết ứng viên có các mục: Sản phẩm/Domain (theo từng vị trí), Kỹ năng, Học vấn, Ngoại ngữ, Chứng chỉ.
   - Mỗi giá trị xem được đoạn trích nguồn (evidence).
   - HR được xác nhận / sửa / xóa mềm / thêm tay (ORIGIN=USER). Có kiểm tra quyền như phần kinh nghiệm hiện tại. Ghi HISTORY.
   - UI theo hệ thiết kế hiện có (`frontend/DESIGN.md`, Impeccable). Tiếng Việt.
5. **Chạy lại cho dữ liệu cũ**:
   - **Mapping v3:** dùng `MAPPING.REMAP_RUNS` với cấu hình v3 để trích lại các CV đã có. Kiểm tra cơ chế này chạy đúng với v3, bổ sung nếu thiếu; viết runbook ngắn trong `docs/`.
   - **OCR lại** (quyết định chủ dự án 29/11, gộp vào phase này): thêm thao tác quản trị tạo job OCR mới cho tài liệu đã có, theo 1 tài liệu hoặc 1 đợt nhập. Yêu cầu:
     - generation = max + 1, profile hiện hành (ví dụ profile `gray` của O1);
     - chỉ tạo khi tài liệu không còn job đang chạy (`UQ_OCR_ACTIVE_DOCUMENT`);
     - giữ nguyên PDF gốc và mọi kết quả OCR cũ.
     Sau khi OCR mới xong, mapping chạy tiếp theo luồng hiện có; dữ liệu HR đã sửa đi vào PROPOSALS.
6. **Không làm**:
   - truy vấn/xếp hạng search; sửa `SEARCH.CANDIDATE_INDEX`, chỉ được thêm hook "ứng viên đã đổi" nếu đã có sẵn cơ chế;
   - chuẩn hóa AI cho sản phẩm/kỹ năng (catalog sản phẩm);
   - Batch API; đổi thông tin cá nhân; nới quy tắc evidence.

## Nguyên tắc bắt buộc
- Không xóa/ghi đè PDF gốc và raw text. Không bịa dữ liệu. Không tự gộp ứng viên. Backend nắm quyền ghi DB.
- Không log nội dung CV/giá trị trích xuất; issue và log chỉ chứa mã và số đếm.
- Gender không dùng để lọc/xếp hạng.
- Test chỉ dùng dữ liệu tổng hợp tự bịa. Agent không đọc CV/OCR/gold thật, không gọi API LLM thật, không đọc key hay `.env*` thật.
- Migration Flyway bất biến; giữ quy ước tên/schema hiện có.

## Gợi ý chia slice (Primary tự quyết trong plan; mỗi PR ≤ ~400 dòng code, xếp chồng)
- A: migration + entity/repository + bảng tra DEGREE_LEVEL/LANGUAGE_CODE + seed DOMAIN + docs/db.
- B: hợp đồng v3 ở backend (definition/revision, verifier `extended`, lưu result schema mới) + tài liệu contract.
- C: llm-worker `pull` gửi `extended` (bỏ chặn v3) + test end-to-end với worker giả lập.
- D: publication → bảng mới (thay/đề xuất/lịch sử, gắn sản phẩm–vị trí, gộp trùng).
- E: API + UI xem/sửa/xóa/thêm tay + evidence.
- F: OCR lại (admin) + kiểm tra remap v3 + runbook.

## Check
- Mỗi slice: check affected theo VERIFICATION.md (backend: Java 25 + PostgreSQL 17 test container; worker: CPython 3.14.8 WSL + ruff; frontend: lint/test/build).
- Full gate một lần trên PR cuối. Máy chủ dự án từng hết RAM khi chạy full gate: chạy tuần tự từng phần, không chạy song song.
