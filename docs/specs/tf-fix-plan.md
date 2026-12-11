# Plan TF-FIX F2 — Chạy lại: mỗi CV 1 lần OCR 2.1 + 1 lần LLM engine 3.0

Trạng thái: **chờ chủ dự án duyệt** (brief TF-FIX 11/12/2026, §F2). Mức 3 (async/job mapping).
Base: `develop` @ 0b003e3. Chưa có code F2; plan này chỉ mô tả thay đổi sẽ làm sau khi duyệt.

## 1. Hiện trạng (đã đọc code)

- `MappingService.scan` quét **mọi** `INGESTION.EXTRACTIONS` (`StoredOcrExtractionReader.scanAfter`, chỉ lọc theo ID),
  enqueue job cho config đang active; `activate` đặt `SCAN_AFTER_ID=0` nên kích hoạt config mới quét lại toàn bộ,
  kể cả extraction cũ đã có bản mới hơn. Unique `(EXTRACTION_ID, CONFIG_ID, ENGINE_VERSION)` + `ON CONFLICT DO NOTHING`
  chỉ chặn trùng cùng extraction, không chặn hai extraction của cùng tài liệu.
- Claim (local `MappingRepository.claim`, remote `MappingRemoteRepository.ready`) chỉ lọc trạng thái/engine/
  `engineCompatibility`; **không** kiểm config còn active, extraction còn mới nhất, hay tài liệu đang OCR lại.
- Remap (`RemapRepository.select`) đã chỉ chọn extraction mới nhất, nhưng chốt `UPPER_EXTRACTION_ID` lúc tạo:
  tạo lượt remap khi OCR lại chưa xong ⇒ chọn extraction cũ (lúc đó còn là mới nhất).
- Hệ quả với runbook TF hiện tại (bật v6 → OCR lại → remap ALL): một CV có thể gọi LLM 2 lần
  (extraction OCR 2.0 do scan/remap + extraction OCR 2.1 sau khi OCR xong). Remap ALL sau đó không thêm lượt
  gọi cho cùng extraction (ON CONFLICT) nên là bước thừa.
- Không module nào ngoài `mapping` đọc `MAPPING.JOBS` (đã grep).

## 2. Thay đổi đề xuất (không migration)

1. **Scan chỉ lấy extraction đủ điều kiện** — `OcrExtractionReader` (API ingestion) thêm điều kiện cho `scanAfter`:
   extraction là bản mới nhất của tài liệu (`NOT EXISTS newer` như remap) **và** tài liệu không có OCR job
   `PENDING/PROCESSING`. Phân trang theo ID giữ nguyên; bản bị bỏ qua vì đang OCR sẽ được quét lại ở vòng sau
   (cursor về 0 cuối mỗi lượt quét). Đặt SQL ở ingestion (sở hữu bảng), mapping chỉ gọi qua API.
2. **Claim có chốt chặn** (local `claim` và remote `ready`, cùng một điều kiện SQL dùng chung):
   job chỉ được claim khi (a) `CONFIG_ID` = `SETTINGS.ACTIVE_CONFIG_ID`, (b) extraction là mới nhất của tài liệu,
   (c) tài liệu không có OCR job `PENDING/PROCESSING`. Điều kiện (b)(c) đọc bảng ingestion qua view/hàm SQL
   do ingestion cung cấp (hoặc predicate SQL đặt trong `ingestion/api`), không viết thẳng tên bảng ingestion
   rải rác trong mapping.
3. **Đóng job thừa** để không treo hàng đợi/đếm remap: job `PENDING` có extraction đã bị thay ⇒
   `STATUS='FAILED'`, `ERROR_CODE='EXTRACTION_SUPERSEDED'`, `COMPLETED_AT` đặt, không retry (bước dọn có giới hạn
   số dòng, chạy trong transaction scan; log chỉ jobId/documentId). Job của **config không active** thì
   **giữ PENDING, chỉ không claim** (khớp mục Rollback hiện có: bật lại config cũ thì job chạy tiếp; nếu đóng
   FAILED thì unique key chặn enqueue lại). Job đang `PROCESSING` không bị cắt; publish đã có stale-check.
4. **Đếm capacity remap** (`RemapRepository.lockPendingCapacity`) chỉ tính job của config đang active, để job
   v5 PENDING bị bỏ lại không chặn remap v6.
5. **Runbook** `docs/llm/tf-runbook.md` mục 4 viết lại thành một quy trình (bên dưới); bỏ bước remap ALL.

Không đổi: upload mới (1 OCR + 1 LLM), remap thường không OCR lại, proposal/HR edit, stale-check publish,
contract worker/llm-worker, schema DB. `ERROR_CODE` của `MAPPING.JOBS` là `varchar(40)` không có CHECK giá trị
⇒ không cần migration.

## 3. Quy trình rerun mới (runbook)

1. SQL chỉ đọc **trước**: số tài liệu sẽ OCR lại theo batch, số job mapping v6 dự kiến (= số tài liệu có extraction
   mới nhất đủ điều kiện), số job PENDING theo config. Chỉ in số đếm.
2. Dừng llm-worker (không claim gì trong lúc chuyển).
3. Tạo OCR lại theo batch (API hiện có, ≤1000/đợt; thử trước 1 batch nhỏ).
4. Bật config v6 (definition-file/revision, khởi động lại backend). Bước 3 và 4 đổi thứ tự được: khi llm-worker dừng,
   job trên tài liệu đang OCR hoặc extraction cũ không được claim; job v5 không được claim vì config không active.
5. Chạy llm-worker TF. Mỗi tài liệu: OCR 2.1 xong ⇒ scan enqueue đúng 1 job v6 trên extraction mới; job v6 lỡ
   tạo trên extraction cũ bị đóng `EXTRACTION_SUPERSEDED`, không gọi LLM.
6. SQL chỉ đọc **sau**: job engine 3.0 theo trạng thái; số tài liệu có >1 job engine 3.0 `COMPLETED` (kỳ vọng 0);
   số `EXTRACTION_SUPERSEDED`. Rồi rebuild search index, bench như cũ.

Tài liệu OCR lại thất bại/không admitted: extraction cũ vẫn là mới nhất ⇒ map 1 lần bằng v6 (vẫn 1 LLM/CV).

## 4. Test (tích hợp, Postgres test, worker giả đếm claim/attempt; dữ liệu tự bịa)

1. Scan bỏ extraction cũ khi có bản mới; bỏ tài liệu có OCR job PENDING/PROCESSING, quét lại sau khi OCR xong.
2. Claim local + remote: không claim job extraction cũ (job bị đóng `EXTRACTION_SUPERSEDED`), job tài liệu đang OCR
   (giữ PENDING), job config không active (giữ PENDING); bật lại config cũ ⇒ claim được.
3. Kịch bản chuẩn N=3 tài liệu (OCR 2.0 + kết quả v5): theo runbook, hai thứ tự (OCR lại trước / bật v6 trước,
   llm-worker dừng trong lúc chuyển) ⇒ đúng N claim engine 3.0, tất cả trên extraction OCR 2.1, 0 trên extraction cũ.
4. Remap tạo khi OCR lại chưa xong ⇒ job extraction cũ không được claim.
5. Test hiện có (upload, remap, proposal, stale-check, remote claim) giữ nguyên assertion; full backend test.

## 5. Phạm vi và chia PR

Một PR (Mức 3), ước tính ~150–250 dòng main: `ingestion/api|service` (scan predicate), `mapping/repository`
(claim/ready/capacity/đóng job), `mapping/service/MappingService`, test `backend/src/test/**`,
`docs/llm/tf-runbook.md`. Loại trừ: migration, worker, llm-worker, frontend, CI.
Check: affected mapping/ingestion rồi full `./gradlew test`; verifier; reviewer 1 lượt + 1 delta.

## Open Questions

1. **Cách đóng job extraction cũ:** đề xuất `FAILED` + `ERROR_CODE='EXTRACTION_SUPERSEDED'` (không migration).
   Phương án khác: thêm trạng thái `SUPERSEDED` (migration V24, rõ nghĩa hơn trong thống kê, nhưng sửa CHECK +
   mọi chỗ đếm trạng thái). Khuyến nghị: không migration.
2. **Job config không active:** đề xuất giữ PENDING (không claim) thay vì đóng, để rollback bật lại config cũ vẫn chạy.
   Đổi lại, số job PENDING của config cũ còn lại trong bảng (chỉ là số đếm; capacity remap không tính chúng).
3. **Dừng llm-worker trong runbook** là điều kiện để hai thứ tự cho cùng kết quả. Nếu không muốn dừng worker, cần
   cờ tạm dừng mapping riêng (thêm cấu hình) — khuyến nghị không thêm, dùng bước dừng worker.
