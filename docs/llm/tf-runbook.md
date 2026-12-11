# Runbook TF: OCR 2.1, engine 3.0 và search v2

Áp dụng cho slice TF-06..TF-18. Chủ dự án chạy các bước sau; agent không thao tác môi trường thật.
Mọi lệnh dùng `BASE` và tài khoản ADMIN đã được phép; cookie/token chỉ giữ cục bộ, không đưa vào Git hoặc log.
Không chứa secret, đường dẫn thật hoặc dữ liệu CV.

## 1. Thứ tự deploy

1. Backend trước: slice 06-07 (nhận OCR 2.1, config v6, engine 3.0, envelope 5) cùng migration V21-V23
   (Flyway tự áp khi khởi động; không sửa migration đã áp dụng). Backend 2.1 phải lên trước worker OCR 2.1.
2. Worker sau backend: llm-worker (slice 08-09) rồi worker OCR (slice 10).
3. Sau khi cả hai chạy ổn mới rerun (mục 4). Chưa bật engine 3.0 cho đến khi chủ dự án chạy bench và
   không có chỉ số hiện có nào giảm (xem mục 5).

## 2. Cấu hình backend (config v6 + engine 3.0)

> Chạy bench (mục 5) ở **môi trường thử** trước; chỉ active config v6 trên production khi bench không làm giảm chỉ số hiện có. Nếu bench giảm: dừng, không active v6 (hoặc làm mục 6 Rollback).

```properties
cv.mapping.definition-file=<repo>/backend/src/main/resources/mapping/llm-extraction-config-v3.json
cv.mapping.revision=llm-extraction-v3-r1
CV_MAPPING_REMOTE_ENABLED=true
```

`revision` lấy từ [definition v6](../../backend/src/main/resources/mapping/llm-extraction-config-v3.json)
(`schemaVersion: 6`, `engineCompatibility: llm-extraction/3.0`). Giữ cấu hình worker remote
(`credential-sha256`, worker ID) như [runbook L6](runbook-l6-remote-e2e.md) và
[mẫu properties](llm-remote-properties-example.md). Hợp đồng: [remote template](../contracts/llm-remote-template.md).
Khởi động lại backend để kích hoạt config; remap chốt `CONFIG_ID` lúc tạo lượt chạy.

## 3. Cấu hình worker

- llm-worker: `CVC_LLM_EXTRACTION=tf` cùng điều kiện sẵn có (`CVC_LLM_PROMPT_RULES=v4`, mode `whole`,
  evidence `quote`, name style `clean`); `pull` quảng bá và nhận job `llm-extraction/3.0`. Chi tiết:
  mục "Extraction `tf`" trong [llm-worker/README.md](../../llm-worker/README.md).
- Worker OCR 2.1 (đọc hyperlink nhúng): triển khai theo hướng dẫn worker
  ([worker/README.md](../../worker/README.md)) sau khi backend nhận 2.1.

## 4. Các bước rerun

1. OCR lại toàn bộ để có link nhúng, theo từng batch (tối đa `cv.batch.max-files` tài liệu/batch, trần cứng 1000; batch lớn hơn bị từ chối
   `400 BATCH_TOO_LARGE`). Tài liệu không thuộc batch nào (BATCH_ID null) dùng API từng tài liệu:

   ```bash
   curl -fsS -b "$COOKIE_JAR" -H "X-XSRF-TOKEN: $CSRF" -X POST \
     "$BASE/api/admin/batches/<batchId>/ocr-reruns"
   # => {"selected":N,"queued":N,"skippedActive":0,"skippedNotAdmitted":0}
   curl -fsS -b "$COOKIE_JAR" -H "X-XSRF-TOKEN: $CSRF" -X POST \
     "$BASE/api/admin/documents/<documentId>/ocr-reruns"
   # => 202 {"jobId":..,"generation":..}; 409 OCR_JOB_ACTIVE / OCR_NOT_ADMITTED; 404
   ```

   Mỗi lần gọi tạo job generation = MAX+1 theo chính sách admission hiện hành; PDF, job, attempt và extraction
   cũ giữ nguyên. Gọi lại khi job còn PENDING/PROCESSING chỉ đếm vào `skippedActive`.
2. Chờ OCR xong: extraction mới ⇒ mapping scan hiện có xử lý ⇒ publish (bản mới nhất thắng; HR đã sửa ⇒ proposal).
3. Remap engine 3.0 sau khi config v6 đã active (xem [remap-runbook](../search/remap-runbook.md)):
   `POST /api/admin/mapping/remaps` với `{"scope":"ALL"}` hoặc `{"scope":"BATCH","batchId":<id>}`.
   Mã `ISSUE` mới được chấp nhận: `CONTACT_IN_REFERENCE`, `LINK_INVALID`, `TEMPLATE_EVIDENCE_INVALID`, `TEMPLATE_VALUE_INVALID`, `TEMPLATE_TRUNCATED`
   và mã llm-worker `V3_LIMIT_EXCEEDED`, `DOMAIN_INVALID`, `DOMAIN_NOT_IN_TABLE`, `EDUCATION_EMPTY`, `PRODUCT_UNLINKED`.
4. Rebuild search index (tính lại `ABOUT_FOLDED`, khóa tên tỉnh): `POST /api/admin/search/rebuild`
   ([search-v2-runbook](../search/search-v2-runbook.md)). Đổi tỉnh làm kết quả lọc theo tỉnh cũ thay đổi - đúng
   thiết kế; rebuild sau deploy.
5. Bench search v2 do chủ dự án chạy ([search-v2-eval](../search/search-v2-eval.md)).

## 5. Kiểm tra

- Đếm job OCR theo generation/trạng thái (SQL chỉ đọc trên `INGESTION.PROCESSING_JOBS`):
  `SELECT "STATUS", count(*) FROM "INGESTION"."PROCESSING_JOBS" WHERE "GENERATION" > 1 GROUP BY 1;`
- Đếm job mapping engine 3.0 theo trạng thái (`MAPPING.JOBS`, `ENGINE_VERSION='llm-extraction/3.0'`) và theo
  `REMAP_RUN_ID`; `GET /api/admin/mapping/remaps/{id}` cho tiến độ.
- Đếm issue code TF trong `MAPPING.RESULTS` bằng cách đọc mảng `issues` (không in nội dung CV).
- Bench: không giảm chỉ số hiện có (ví dụ vị trí 0,93/0,96); giảm thì dừng, không bật engine 3.0.
  Bước dừng: nếu bench giảm, dừng ở đây (chưa remap/bật engine 3.0 trên production) và theo mục 6.
- Rủi ro đo trong bench: số liên hệ nằm sau tiêu đề References; trùng giữa training và certificates.
- Liên hệ ứng viên bị gán cho người tham chiếu: số hồ sơ có email/phone của ứng viên trùng email/phone của một
  người tham chiếu (mục tiêu 0). SQL chỉ đọc, chỉ in số đếm, không in giá trị:

  ```sql
  SELECT count(DISTINCT p."CANDIDATE_ID") FROM "CANDIDATE"."PROFILES" p
  JOIN "CANDIDATE"."REFERENCES" r ON r."CANDIDATE_ID" = p."CANDIDATE_ID" AND NOT r."DELETED"
  WHERE lower(btrim(p."EMAIL")) = lower(btrim(r."EMAIL"))
     OR regexp_replace(p."PHONE", '[^0-9]', '', 'g') <> ''
        AND regexp_replace(p."PHONE", '[^0-9]', '', 'g') = regexp_replace(r."PHONE", '[^0-9]', '', 'g');
  ```

  Giới hạn: phone so theo chuỗi chữ số, chưa quy đổi +84/0 nên số thực tế có thể cao hơn.

## 6. Rollback

Không xóa dữ liệu. Để quay lại: đặt lại `cv.mapping.definition-file`/`revision` về config trước
(ví dụ v5 engine 2.0) và `CVC_LLM_EXTRACTION=v3`, khởi động lại; job engine 3.0 còn `PENDING` không bị xóa,
chỉ không được nhận. Extraction OCR cũ vẫn còn nên remap lại bằng config cũ khôi phục kết quả trước đó.
Job OCR rerun còn active có thể để worker hoàn tất; không sửa/xóa job, attempt hoặc extraction thủ công.
