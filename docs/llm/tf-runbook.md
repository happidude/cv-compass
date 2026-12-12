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

## 4. Quy trình rerun (một quy trình duy nhất)

Mục tiêu: mỗi CV đúng 1 lần OCR 2.1 và 1 lần LLM engine 3.0 trên extraction OCR 2.1. Không remap `ALL` sau khi OCR
lại (thừa: extraction mới đã có job engine 3.0 do scan tạo). Chỉ cần OCR lại + bật config v6.

1. **Đếm trước** (SQL chỉ đọc, chỉ in số đếm, không in nội dung CV). Ghi lại để so với bước 8:

   ```sql
   -- Số tài liệu sẽ OCR lại (theo batch, đổi điều kiện nếu OCR toàn bộ).
   SELECT count(*) FROM "INGESTION"."DOCUMENTS" WHERE "BATCH_ID" = <batchId>;
   -- Job mapping theo config/engine/trạng thái (kỳ vọng sau rerun: job v6 = số tài liệu).
   SELECT j."CONFIG_ID", j."ENGINE_VERSION", j."STATUS", count(*)
   FROM "MAPPING"."JOBS" j GROUP BY 1, 2, 3 ORDER BY 1, 2, 3;
   -- Job engine 3.0 đã COMPLETED theo tài liệu (kỳ vọng 0 tài liệu có > 1 sau rerun).
   SELECT count(*) FROM (
     SELECT e."CV_DOCUMENT_ID" FROM "MAPPING"."JOBS" j
     JOIN "INGESTION"."EXTRACTIONS" e ON e."ID" = j."EXTRACTION_ID"
     WHERE j."ENGINE_VERSION" = 'llm-extraction/3.0' AND j."STATUS" = 'COMPLETED'
     GROUP BY 1 HAVING count(*) > 1) t;
   ```

2. **Dừng llm-worker** (không claim gì trong lúc chuyển). Backend, OCR worker và scan vẫn chạy.
3. **Thử 1 batch nhỏ trước** (vài tài liệu), chạy hết các bước 4-8 trên batch đó và kiểm số đếm, rồi mới làm phần còn lại.
4. **Tạo OCR lại theo batch** (tối đa `cv.batch.max-files` tài liệu/batch, trần cứng 1000; batch lớn hơn bị từ chối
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
5. **Bật config v6** (`cv.mapping.definition-file`/`revision`, khởi động lại backend). Bước 4 và 5 đổi thứ tự được: khi
   llm-worker dừng, job trên tài liệu đang OCR hoặc trên extraction đã cũ không được claim, và job của config cũ
   (v5) không được claim vì config không còn active (giữ `PENDING`).
6. **Chờ OCR xong rồi chạy llm-worker TF** (`CVC_LLM_EXTRACTION=v3`). Với mỗi tài liệu: OCR 2.1 xong ⇒ scan tạo đúng
   1 job v6 trên extraction mới. Job v6 lỡ tạo trên extraction cũ bị scan đóng `FAILED` + `ERROR_CODE='EXTRACTION_SUPERSEDED'`
   (không gọi LLM, không tính là lỗi trong tiến độ remap). Tài liệu OCR lại thất bại/không admitted giữ extraction cũ
   là mới nhất ⇒ vẫn map đúng 1 lần bằng v6.
7. Mã `ISSUE` mới được chấp nhận cho remap sau này: `CONTACT_IN_REFERENCE`, `LINK_INVALID`, `TEMPLATE_EVIDENCE_INVALID`,
   `TEMPLATE_VALUE_INVALID`, `TEMPLATE_TRUNCATED` và mã llm-worker `V3_LIMIT_EXCEEDED`, `DOMAIN_INVALID`,
   `DOMAIN_NOT_IN_TABLE`, `EDUCATION_EMPTY`, `PRODUCT_UNLINKED`. Remap (xem [remap-runbook](../search/remap-runbook.md))
   chỉ dùng cho nhu cầu khác, không phải bước của quy trình này.
8. **Đếm sau** (chạy lại các SQL ở bước 1 cộng thêm):

   ```sql
   SELECT count(*) FROM "MAPPING"."JOBS"
   WHERE "ERROR_CODE" = 'EXTRACTION_SUPERSEDED' AND "CONFIG_ID" = <idCủaConfigV6>;
   ```

   Kỳ vọng (câu đếm lọc theo `CONFIG_ID` của v6): số tài liệu có > 1 job engine 3.0 `COMPLETED` = 0; job engine 3.0 `COMPLETED` = số tài liệu đã OCR lại.
9. Rebuild search index (tính lại `ABOUT_FOLDED`, khóa tên tỉnh): `POST /api/admin/search/rebuild`
   ([search-v2-runbook](../search/search-v2-runbook.md)). Đổi tỉnh làm kết quả lọc theo tỉnh cũ thay đổi - đúng
   thiết kế; rebuild sau deploy.
10. Bench search v2 do chủ dự án chạy ([search-v2-eval](../search/search-v2-eval.md)).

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
chỉ không được nhận (backend chỉ claim job engine LLM của config đang active, nên bật lại config cũ thì job config cũ còn `PENDING` chạy tiếp; riêng job `PENDING` của config cũ nằm trên extraction đã bị OCR 2.1 thay thế sẽ bị scan đóng `EXTRACTION_SUPERSEDED` và không chạy lại). Extraction OCR cũ vẫn còn nên remap lại bằng config cũ khôi phục kết quả trước đó.
Job OCR rerun còn active có thể để worker hoàn tất; không sửa/xóa job, attempt hoặc extraction thủ công.
