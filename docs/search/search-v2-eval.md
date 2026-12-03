# Đo chất lượng Search v2

Bộ đo: `backend/src/test/resources/search-quality/` (84 hồ sơ, 40 câu, tự bịa hoàn toàn), chạy bằng
`SearchQualityIntegrationTests` trên schema cô lập. Nhãn 2 = rất đúng, 1 = chấp nhận được.

Cách chạy, từ `backend/` (PostgreSQL 17 test, `TEST_DB_*`):
`./gradlew test --tests 'com.cvcompass.backend.SearchQuality*' -i`. Dòng tổng hợp là `SEARCH_QUALITY …`,
bảng theo câu ở `build/reports/search-quality/d4a.csv` và `v2.csv`
(chỉ mã câu + số, trung bình 10 lượt).

Cách đo: nạp hồ sơ theo 10 thứ tự ngẫu nhiên seed cố định (1–10), vì D4a phá hòa điểm theo ID;
báo trung bình và min–max. Dữ liệu có chủ ý không sạch: khoảng 40% vị trí đích thiếu sản phẩm; 8/71 vị trí đích
của hồ sơ liên quan chưa liên kết danh mục; một số hồ sơ thiếu tỉnh, năm sinh, giới tính, ngôn ngữ.

Quy tắc nhãn chủ dự án đã duyệt (02/12/2026): thiếu tỉnh ở câu lọc tỉnh mà khớp phần còn lại → 1; domain khớp qua
ngành công ty (6 mã) mà không có sản phẩm đúng domain → 1; Giám đốc marketing cho câu Head of Marketing → 1.
Các nhãn còn lại do agent chấm, chủ dự án chưa duyệt từng nhãn.

- Tập `core` (8 câu): chỉ chức danh, công ty (gồm công ty con), tỉnh, tức phần D4a hỗ trợ đủ.
- Tập `all` (40 câu): thêm sản phẩm, domain, nhiều chức danh, tắt công ty con, năm sinh, giới tính, ngôn ngữ.
  Adapter D4a chỉ gửi chức danh đầu tiên, công ty (luôn gồm công ty con), tỉnh, và `industry` khi domain thuộc
  6 mã trùng tên với bảng ngành; bỏ qua các tiêu chí còn lại. Câu chỉ có sản phẩm/domain thì gửi vào từ khóa `q`.

## Mốc D4a (02/12/2026, code search @ 594952b)

| Tập | Số câu | Precision@10 | nDCG@10 | Recall@30 | Khớp chéo |
| --- | --- | --- | --- | --- | --- |
| core | 8 | 0,663 | 0,913 (0,911–0,915) | 0,796 | 5 |
| all | 40 | 0,388 | 0,543 (0,530–0,573) | 0,680 | 61 |

Khớp chéo = tổng số hồ sơ bẫy (đủ tiêu chí nhưng ở các vị trí khác nhau, không vị trí nào khớp hết)
nằm trong top 30 của các câu, trung bình mỗi lượt. Chỉ số không ghi khoảng là giống nhau ở cả 10 lượt.

Giới hạn:
- Số trên dữ liệu giả, chỉ dùng để so D4a với v2, không phải độ chính xác trên CV thật.
- Adapter chọn công ty theo `companyId` (đường chính của UI); D4a còn nhận tên công ty dạng chữ (`company`), bộ đo không dùng.
- Trần Precision@10 thấp hơn 1 vì nhiều câu có ít hơn 10 hồ sơ liên quan.
- nDCG@10 của D4a trên `core` đã cao; phần cải thiện chính của v2 được kỳ vọng ở `all` và khớp chéo.

## S6 — so sánh và gate

Số dưới đây do chủ dự án cung cấp từ S3b, 10 lượt; **không phải phép đo mới của S6**.

| Tập | Engine | P@10 | nDCG@10 | R@30 | Khớp chéo |
| --- | --- | --- | --- | --- | --- |
| core | D4a | 0,662500 | 0,912659 | 0,795969 | 5 |
| core | v2 | 0,700000 | 0,903071 | 0,812888 | 0 |
| all | D4a | 0,387500 | 0,543195 | 0,679908 | 61 |
| all | v2 | 0,450000 | 0,799520 | 0,775137 | 0 |

nDCG core của S3b giảm **0,009588**. Primary đã chạy DB và phân tích trên hồ sơ giả;
S6 bổ sung khớp tên/bí danh cho dòng chưa liên kết theo quyết định Primary (design §7–8).
Giữ các tham số dưới đây; phần sửa là khôi phục kết quả khớp đúng, không thêm tín hiệu xếp hạng:

| Property trong `cv.search.v2` | Giá trị chọn cho S6 |
| --- | --- |
| `product-similarity` | 0,5 |
| `free-text-similarity` | 0,5 |
| `group-score` | 0,7 |
| `suggest-similarity` | 0,3 |

Phân tích do Primary cung cấp, chỉ dùng khóa hồ sơ giả:

- SQ06 bỏ sót p51: vị trí CTO có COMPANY_ID NULL nhưng companyRaw bằng tên công ty đã chọn.
- SQ10 bỏ sót p33: TITLE_ID NULL nhưng titleRaw bằng bí danh DONE của chức danh đã chọn.
- D4a có thể tìm được hai hồ sơ qua khớp chéo; v2 cần khớp tên/bí danh trên chính dòng vị trí,
  không nới luật cùng vị trí. Bổ sung seed qua phép `=` trên TITLE_FOLDED/COMPANY_FOLDED,
  tra mảng tên/bí danh bằng một CTE trước truy vấn và trả evidence ALIAS; công ty con là GROUP.
- p29 ở SQ03/SQ09 có cấp HEAD thay vì DIRECTOR; p26 ở SQ09 có tỉnh cũ thuộc mã 79.
  Đây là hành vi đúng spec, giữ nguyên. Không đổi nhãn/fixture/câu hỏi hoặc luật tương đương/tỉnh.

Core không dùng sản phẩm/chữ tự do nên đổi ngưỡng similarity không khắc phục mất hai kết quả
trên. Chưa có số theo từng câu của lần đo S6 trong sandbox: xem PR Primary sau khi chạy.

| Tập | Engine | P@10 cuối S6 | nDCG@10 cuối S6 | R@30 cuối S6 | Khớp chéo cuối S6 |
| --- | --- | --- | --- | --- | --- |
| core | D4a | xem PR | xem PR | xem PR | xem PR |
| core | v2 | xem PR | xem PR | xem PR | xem PR |
| all | D4a | xem PR | xem PR | xem PR | xem PR |
| all | v2 | xem PR | xem PR | xem PR | xem PR |

`SearchQualityIntegrationTests` nay so **trung bình 10 seed**, cùng bộ nhãn, cùng seed 1–10:
v2 ≥ D4a + **0** cho từng P@10, nDCG@10, R@30 ở **cả core và all**, và cross v2 = 0
trong mọi lượt. Không có dung sai âm, không làm tròn trước assertion. Chọn trung bình thay
cho min(v2) ≥ max(D4a) vì phá hòa theo ID thay đổi giữa seed; CSV và min–max vẫn được giữ
để xem dao động. Primary điền kết quả cuối sau khi chạy lại; không dùng số S3b để chứng minh
source S6 đã vượt gate.

Trước assertion, dòng `SEARCH_QUALITY_CORE_REGRESSION id=… d4a_ndcg10=… v2_ndcg10=… delta=…`
in từng mã câu core bị giảm với số trung bình 10 lượt, không in hồ sơ hay nội dung câu.
Đối chiếu hai CSV với nhãn giữ nguyên để phân biệt mất kết quả với đổi thứ tự trong nhóm.

## Hiệu năng 100k — opt-in

Chạy riêng từ `backend/`, Java 25/PostgreSQL 17 test với `TEST_DB_*` đã chuẩn bị:

```powershell
$env:CV_SEARCH_PERF='true'
try {
    .\gradlew.bat test --tests 'com.cvcompass.backend.SearchV2PerformanceIntegrationTests' --rerun-tasks -i
} finally {
    Remove-Item Env:CV_SEARCH_PERF
}
```

Mặc định assumption trong `@BeforeAll` bỏ qua trước khi chuẩn bị test instance/Spring context,
không tạo DB hay nạp dữ liệu 100k trong suite thường. Biến môi trường được chọn vì Gradle
test JVM không tự nhận mọi `-D` từ JVM chạy Gradle; không cần đổi build/dependency.

Test tạo DB riêng bằng `IsolatedPostgresSchema`, chỉ sinh dữ liệu giả tại đó rồi đóng/xóa
DB test theo helper hiện có. 100k hồ sơ đại diện 100k CV, 500k vị trí (5/hồ sơ), danh mục
giả, sản phẩm trên 70% hồ sơ; có dữ liệu lọc thiếu. Không tạo file PDF/OCR. Dùng
`generate_series` và `INSERT … SELECT` cho bảng nguồn/chỉ mục, sau đó `ANALYZE` và refresh
gợi ý thật. Cách này tránh 100k transaction indexer; từng cặp công ty/chức danh khác nhau
trong một ứng viên nên mỗi vị trí là nhóm riêng, không thay luật gom nhóm nghiệp vụ.
Đây là đo query/HTTP, không đo tốc độ indexer hay OCR.

25 truy vấn gồm chức danh, công ty mẹ, công ty + sản phẩm + ngôn ngữ, sản phẩm/domain,
chữ tự do và bộ lọc năm sinh/giới tính; gợi ý gồm prefix và lỗi gõ để đi qua fuzzy.
Một vòng warmup toàn workload, ba vòng đo (75 mẫu/endpoint), tính percentile bằng
nearest-rank, gồm HTTP, xác thực session, validation và evidence. Dòng duy nhất
`SEARCH_V2_PERF …` ghi p50/p95 và kích thước workload. Assertion search p95 < 1000 ms,
suggest p95 < 150 ms; không ép planner dùng index.

Nếu vượt ngưỡng, trước khi fail test ghi EXPLAIN ANALYZE/BUFFERS của SQL search thật
vào `backend/build/reports/search-v2-perf/<số>.json`, kèm `summary.txt` (mã truy vấn,
node gốc, execution_ms, rows). Đây chỉ là dữ liệu giả; cần xem cây con/buffers trong JSON
để tìm scan/sort/join tốn chi phí. Chẩn đoán suggest còn cần verifier thu EXPLAIN prefix/fuzzy
nếu riêng suggest chậm. Không tự thêm hạ tầng khi không đạt.

## Trạng thái kiểm chứng S6

- Gradle/test chất lượng/hiệu năng/Spotless/full gate: **NOT_RUN** trong sandbox theo brief.
  Đã format các file Java thay đổi bằng google-java-format 1.36.1 AOSP có sẵn trong cache,
  không cài tool hay chạy Gradle; việc này không thay compile/Spotless gate.
- Chưa có p50/p95 hoặc EXPLAIN mới; chưa thể xác nhận mục tiêu hiệu năng.
- Test tích hợp bổ sung tên/bí danh cho dòng chưa liên kết, includeGroup bật/tắt, KIND/STATE,
  điểm/evidence, không suy tương đương/ngành và không khớp chéo. Ca EXPLAIN dùng SQL thực
  kiểm tra equality seed có thể dùng GIN trigram TITLE_FOLDED/COMPANY_FOLDED, cả công ty con;
  Primary chạy PostgreSQL test để xác nhận. Không ép planner trong test hiệu năng 100k.
- `py -3.14` không tìm thấy interpreter qua launcher trong sandbox. Dùng trực tiếp
  `%LOCALAPPDATA%\Programs\Python\Python314\python.exe` (CPython 3.14.8): 6 unittest HTTP giả **PASS**,
  với `-W error::ResourceWarning`; không cài thêm tool. `--help` được kiểm tra riêng.
- Chạy Gradle affected + Spotless, rồi verifier full gate/reviewer theo Mức 3
  trên môi trường có prerequisite; cập nhật bảng và phân tích từng mã câu trước khi nghiệm thu.

Script HTTP và vận hành: [runbook Search v2](search-v2-runbook.md).
