# Đo chất lượng Search v2

Bộ đo: `backend/src/test/resources/search-quality/` (84 hồ sơ và 40 câu, tự bịa hoàn toàn), chạy bằng
`SearchQualityIntegrationTests` trên schema cô lập. Nhãn liên quan 2 = rất đúng, 1 = chấp nhận được.

Cách chạy, từ `backend/` (PostgreSQL 17 test, `TEST_DB_*`):
`./gradlew test --tests com.cvcompass.backend.SearchQuality* -i`. Dòng tổng hợp là `SEARCH_QUALITY …`,
bảng theo câu ở `build/reports/search-quality/d4a.csv` (chỉ id + số).

Tập `core` (8 câu) chỉ dùng chức danh, công ty (gồm công ty con) và tỉnh, tức những gì D4a hỗ trợ đủ.
Tập `all` là cả 40 câu, gồm sản phẩm, domain, nhiều chức danh, tắt công ty con, năm sinh, giới tính, ngôn ngữ.
D4a không tìm được các tiêu chí đó: adapter bỏ qua chúng; câu chỉ có sản phẩm/domain thì gửi vào từ khóa `q`.

## Mốc D4a (02/12/2026, code search @ 594952b)

| Tập | Số câu | Precision@10 | nDCG@10 | Recall@30 | Khớp chéo |
| --- | --- | --- | --- | --- | --- |
| core | 8 | 0,675 | 0,985 | 0,958 | 4 |
| all | 40 | 0,398 | 0,641 | 0,828 | 65 |

Khớp chéo = tổng số hồ sơ bẫy (đủ tiêu chí nhưng ở các vị trí khác nhau) nằm trong top 30 của các câu.

Giới hạn:
- Số liệu trên dữ liệu giả, chỉ dùng để so D4a với v2, không phải độ chính xác trên CV thật.
- Trần Precision@10 thấp hơn 1 vì nhiều câu có ít hơn 10 hồ sơ liên quan.
- nDCG@10 của D4a trên `core` đã gần trần; mức tăng của v2 ở tập này sẽ nhỏ, phần lớn cải thiện nằm ở `all`.
