# Đo chất lượng Search v2

Bộ đo: `backend/src/test/resources/search-quality/` (84 hồ sơ, 40 câu, tự bịa hoàn toàn), chạy bằng
`SearchQualityIntegrationTests` trên schema cô lập. Nhãn 2 = rất đúng, 1 = chấp nhận được.

Cách chạy, từ `backend/` (PostgreSQL 17 test, `TEST_DB_*`):
`./gradlew test --tests 'com.cvcompass.backend.SearchQuality*' -i`. Dòng tổng hợp là `SEARCH_QUALITY …`,
bảng theo câu ở `build/reports/search-quality/d4a.csv` (chỉ id + số, trung bình 10 lượt).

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
