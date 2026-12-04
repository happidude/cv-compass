# CV Compass — Phân tích Search Engine (Search v2)

02/12/2026 · Bản online (Docs): https://claude.ai/artifact/FEWLhWtnowmaqT5anLQYwa

## Tóm tắt

Search nên tra danh mục thành ID rồi khớp bằng SQL trên **cùng một vị trí làm việc**, giữ PostgreSQL, không dùng `LIKE '%…%'` làm cách chính, và chỉ dùng AI làm cố vấn quanh lõi tất định (cùng đầu vào luôn ra cùng kết quả).

- **Trạng thái:** tài liệu phân tích, chưa có kế hoạch triển khai, chưa có code. Thiết kế chi tiết: `search-v2-design.md`.
- **Căn cứ:** source `develop` @594952b (đọc 02/12; phase V3 đã merge slice A–D1, chưa ghi dữ liệu vào bảng mới), brief phase V3 (30/11), bench 20 CV, quyết định của chủ dự án 01–02/12.
- **Không chứa PII**; mọi ví dụ tên công ty, sản phẩm chỉ để minh họa.

## Hiện trạng search (D4a/D4b)

D4a (API) và D4b (UI) **đã merge, chưa nghiệm thu** chất lượng xếp hạng.

Cách đang chạy:

- `SEARCH.CANDIDATE_INDEX`: **một dòng cho mỗi ứng viên**, gom chữ cả hồ sơ (tsvector + cột chữ đã bỏ dấu có index trigram), mảng ID công ty, tập đoàn mẹ, chức danh và các mã nhóm nghề, cấp bậc, ngành, phạm vi.
- Khớp theo ID danh mục, theo `LIKE '%…%'` trên chữ đã bỏ dấu, và gần đúng bằng trigram (so theo từng cụm 3 ký tự).
- Điểm = cộng trọng số cố định của các cờ khớp + `ts_rank`; có `matchReasons`.

| Hạn chế | Ví dụ hỏng |
| --- | --- |
| Khớp chéo giữa các vị trí | Tìm "Giám đốc kinh doanh ở Masan" ra người làm kế toán ở Masan và Giám đốc kinh doanh ở nơi khác |
| Chỉ khớp theo mặt chữ | "TP KD" không khớp "Trưởng phòng kinh doanh" nếu chưa có bí danh |
| `LIKE` khớp chuỗi con | "CEO" khớp vào giữa một từ khác |
| Dữ liệu V3 chưa vào chỉ mục | Chưa tìm được sản phẩm, domain, ngôn ngữ |
| Trọng số tự đặt, chưa đo | Không biết thứ tự top 20–30 có đúng không |

## Nhu cầu khách hàng

Khách hàng là headhunter tuyển vị trí cấp cao (lương 50–200 triệu/tháng); người dùng là 1–3 HR nội bộ, cần top 20–30 ứng viên xếp đúng. Ba mẫu tìm kiếm họ cung cấp:

1. Chức danh – sản phẩm – công ty – khu vực
2. Mẫu 1 + năm sinh
3. Mẫu 2 + giới tính + ngôn ngữ

Các thành phần chia làm hai nhóm: nhóm **danh sách mở** đi vào ô tìm kiếm và phải khớp trên cùng một vị trí; nhóm **danh sách đóng** là bộ lọc chọn sẵn ở cấp ứng viên.

| Thành phần | Nhóm | Cấp | Dữ liệu hiện có |
| --- | --- | --- | --- |
| Chức danh | Mở | Vị trí | Có, có ID danh mục + bí danh (đã merge) |
| Công ty | Mở | Vị trí | Có, có ID + tập đoàn mẹ (đã merge) |
| Sản phẩm / domain | Mở | Vị trí | Bảng EXPERIENCE_PRODUCTS đã tạo (V18), chưa ghi dữ liệu (chờ V3 D2/D3); sản phẩm chưa có danh mục, domain có 27 mã |
| Khu vực (tỉnh/TP) | Đóng | Ứng viên | Có tỉnh nơi ở (63 tỉnh cũ); địa điểm theo vị trí **chưa trích** |
| Năm sinh | Đóng | Ứng viên | Có ngày sinh (E3, trong PROFILES.BASIC); nhiều CV không ghi |
| Giới tính | Đóng | Ứng viên | Có trong thông tin cá nhân khi CV ghi |
| Ngôn ngữ | Đóng | Ứng viên | Bảng LANGUAGES đã tạo (V18, mã ISO), chưa ghi dữ liệu |

Ngoài ba mẫu, HR cần tìm theo **tên, SĐT, email** (khớp chính xác, không xếp hạng).

## Phân tích hướng kiến trúc

Chọn: **PostgreSQL + tra danh mục ra ID + khớp cùng vị trí**. Lý do và phương án khác theo từng quyết định:

| Câu hỏi | Chọn | Vì sao | Phương án khác |
| --- | --- | --- | --- |
| Công cụ search | PostgreSQL (GIN, pg_trgm, tsvector; pgvector nếu cần) | 100k CV ≈ 500k vị trí, 1–3 người dùng; một nguồn dữ liệu, không phải đồng bộ hai hệ thống, VPS ít RAM | ParadeDB/pg_search (BM25 trong Postgres); OpenSearch khi lên hàng triệu hồ sơ |
| Đơn vị khớp | Từng vị trí làm việc | Chức danh + công ty + sản phẩm phải cùng một dòng → hết khớp chéo | Giữ 1 dòng/ứng viên (hiện tại) — sai với mẫu tìm của khách |
| Biến chữ thành điều kiện | Gợi ý khi gõ (autocomplete) + tra danh mục bằng phép `=` | Chính xác, nhanh, HR chỉ chọn được thứ có thật | `LIKE '%…%'` — khớp chéo, không hiểu bí danh, không xếp hạng được |
| Đồng nghĩa | Bí danh đã duyệt; embedding chạy offline để đề xuất bí danh | HR xác nhận trước; VPS không tốn thêm RAM | Embedding chạy trực tiếp trên VPS (xem mục Embedding) |
| AI lúc tìm | Không trong lõi; tùy chọn sau | Lọc phải tất định; AI giúp ở vòng trong (top 30) | AI hiểu câu / xếp lại (xem mục AI qua API) |
| Tên sản phẩm | Khớp gần đúng (trigram) | Chưa có danh mục sản phẩm | Danh mục + phân loại sản phẩm lúc nhập (sau) |

`LIKE` / trigram vẫn có chỗ dùng: gợi ý khi gõ sai, chip chữ tự do, tên sản phẩm. Khớp đầu chữ `LIKE 'masa%'` khác `LIKE '%masa%'`: dùng được index nên nhanh và chính xác.

## Embedding: cách hoạt động và chi phí

Khuyến nghị: chạy embedding **offline** để đề xuất bí danh cho HR duyệt — VPS không tốn thêm RAM; chỉ chạy trên VPS khi bộ câu hỏi chuẩn cho thấy cải thiện rõ.

**Cách hiểu:** embedding đặt mỗi cụm chữ lên một "tấm bản đồ" (một dãy khoảng 384–1024 con số); cụm cùng nghĩa đứng gần nhau. Model chỉ biết gần hay xa, không biết đúng sai, nên chỉ dùng để gợi ý. Ví dụ: "Head of Sales" gần "Sales Manager" nhưng khác cấp bậc.

**Hai thời điểm chạy:** lúc chuẩn bị (nhúng cả danh mục, vài phút, lưu vào Postgres bằng pgvector) và lúc tìm (nhúng cụm HR gõ, vài chục mili-giây trên CPU, rồi tìm mục gần nhất).

| Model | Kích thước | RAM khi chạy (ước lượng) | Ghi chú |
| --- | --- | --- | --- |
| multilingual-e5-small | ~118 triệu tham số | ~0,3–0,6 GB | Nhẹ, hỗ trợ tiếng Việt |
| BGE-M3 | ~568 triệu tham số | ~1–2,5 GB | Mạnh, đa ngôn ngữ |
| Qwen3-Embedding-0.6B | ~600 triệu tham số | ~1–2,5 GB | Mạnh, đa ngôn ngữ |

Lưu trữ vector nhỏ: 50.000 mục × 1024 số ≈ 200 MB. Số RAM là ước lượng, cần đo trên máy thật.

| Cách triển khai | RAM thêm trên VPS | Đổi lại |
| --- | --- | --- |
| A. Offline, đề xuất bí danh (khuyến nghị) | 0 | Chữ chưa có trong danh mục không được mở rộng theo nghĩa |
| B. Model chạy trên VPS | ~0,5–2,5 GB | Khớp theo nghĩa cả chữ lạ |
| C. API embedding | 0 | Phụ thuộc mạng ngoài; tiền không đáng kể |

## AI qua API: giúp ở đâu

AI tăng độ chính xác ở vòng trong (sắp xếp top 20–30) và ở bước nhập dữ liệu, không thay được vòng ngoài (lọc 100k xuống vài trăm). Với 1–3 HR, tiền API không đáng lo; rủi ro thật là độ ổn định, AI bịa và thời gian chờ.

| Chỗ dùng AI | Giải quyết gì | Tăng chính xác? | Chi phí ước tính |
| --- | --- | --- | --- |
| Hiểu yêu cầu / dán JD → chip | Yêu cầu dài nhiều ý | Có, rõ | Dưới 1 cent/lần |
| Phân loại sản phẩm lúc nhập CV | "Omachi" thuộc "mì gói" — cần kiến thức thương hiệu | Có | Gộp vào lượt trích xuất |
| Xếp lại top 30 (nút bấm) | Yêu cầu nằm trong phần mô tả (quy mô team, P&L…) | Có, nhiều nhất ở top 10 | Dưới ~$0,04/lần (ước từ ~$0,0012/CV trích xuất) |
| Đề xuất bí danh offline | Bổ sung danh mục nhanh | Gián tiếp | Rất rẻ |

**Không nên dùng AI cho:** lọc công ty, chức danh, mã; tìm tên/SĐT/email; thay bước lọc vòng ngoài.

| Rủi ro | Cách chặn |
| --- | --- |
| AI bịa kinh nghiệm | Bắt trích nguyên văn làm bằng chứng, backend kiểm câu đó có thật trong CV |
| AI chọn ID không tồn tại | AI chỉ chọn trong danh sách lấy từ danh mục; HR xác nhận chip |
| Thứ tự đổi giữa các lần | Effort thấp + lưu kết quả theo câu hỏi, ứng viên, phiên bản dữ liệu |
| Thiên lệch | Không gửi giới tính, tuổi, ảnh cho AI xếp hạng |
| HR mất niềm tin | Thứ tự AI là chế độ riêng (nút "AI đánh giá"), không thay mặc định |

PII: chủ dự án chấp nhận gửi câu tìm và hồ sơ qua cùng gói API trả phí không dùng dữ liệu như phần trích xuất. Không ghi nguyên câu tìm vào log. Dán JD để sau phase search.

## Dữ liệu, pháp lý và rủi ro

Search không thể chính xác hơn dữ liệu nó tìm trên đó; chỗ yếu nhất hiện là sản phẩm.

| Điểm | Hiện trạng | Hệ quả cho search |
| --- | --- | --- |
| Sản phẩm (bench 20 CV) | 0,39 chấm chặt / 0,67 theo tên lõi | Nhiều người thiếu dữ liệu → nhóm "Chưa rõ" đông; không loại hẳn |
| Vị trí (bench) | 0,93 / 0,96 | Đủ tốt để khớp cùng vị trí |
| Ngôn ngữ (bench) | 0,91 / 1,00 | Dùng được cho bộ lọc |
| Danh mục | 119 công ty, 127 chức danh khởi đầu + chuẩn hóa AI (D5) | Cần thêm bí danh chức danh Việt–Anh, viết tắt (TP, GĐ, VP, Head of…) |
| Địa điểm theo vị trí | Chưa trích | Phần dự phòng của bộ lọc khu vực chưa chạy được |
| Tỉnh | Lưu 63 tỉnh cũ | Cần bảng quy đổi 63 cũ → 34 mới; CV mới có thể ghi tên tỉnh mới |
| Năm sinh, giới tính | Chỉ có khi CV ghi | Không suy đoán (CV ghi "35 tuổi", tên, ảnh → Chưa rõ) |

**Pháp lý (không phải tư vấn luật):** Bộ luật Lao động 2019 Điều 8 cấm phân biệt đối xử trong lao động; ngoại lệ khi xuất phát từ yêu cầu đặc thù của công việc. Chủ dự án đã chọn cho lọc giới tính và năm sinh (phương án c). Đề xuất giữ: hai trường này chỉ lọc, không bao giờ vào điểm xếp hạng. Phần DPIA và chuyển dữ liệu ra nước ngoài vẫn là câu hỏi mở chung của dự án. Nguồn: [Bộ luật Lao động 45/2019/QH14](https://thuvienphapluat.vn/van-ban/lao-dong-tien-luong/Law-45-2019-QH14-Labor-Code-432162.aspx).

**PII trong câu tìm:** HR có thể gõ tên, SĐT, email. Không ghi nguyên câu tìm vào log; tìm theo tên/SĐT/email chạy hoàn toàn trong hệ thống.

## Quyết định của chủ dự án (01–02/12/2026)

| Chủ đề | Quyết định |
| --- | --- |
| Nghiệm thu D4a | Chưa → cần đo mốc (baseline) trước |
| Tiêu chí loại trừ | Không cần |
| Trọng tâm | Chức danh, công ty, sản phẩm/domain + bộ lọc theo 3 mẫu của khách |
| Số năm kinh nghiệm | Cả tổng năm và năm đúng vai trò — chưa làm phase này |
| Lọc "đang làm" | Chưa cần |
| Tên / SĐT / email | Có, khớp chính xác, không xếp hạng thông minh |
| Tập đoàn mẹ | Mặc định bật, công ty con xếp thấp hơn, chip có nút tắt |
| Sản phẩm | HR gõ cả tên cụ thể lẫn loại; phase này khớp tên gần đúng |
| Nhóm tương đương | Có (cùng nhóm nghề + cấp bậc), xếp dưới khớp đúng chức danh |
| Số kết quả | Xếp hạng tốt top 20–30 |
| Người dùng | HR nội bộ; phân quyền làm sau phase search |
| Bộ câu hỏi chuẩn | Tự bịa, bối cảnh headhunter lương 50–200 tr/tháng, làm kỹ |
| Dán JD | Sau phase search |
| Giới tính, năm sinh | Cho lọc cả hai (phương án c), không ghi nhật ký; năm sinh lọc theo **khoảng năm** |
| Khu vực | Ưu tiên địa chỉ hiện tại; không có → địa điểm bất kỳ vị trí nào khớp |
| Tỉnh | Dropdown 34 tỉnh mới có ô tìm; chọn tỉnh mới ra cả ứng viên ở các tỉnh cũ đã sáp nhập |
| Thiếu dữ liệu | Nhóm "Chưa rõ" cuối danh sách |

## Góc nhìn phỏng vấn

Câu chuyện chính: chọn đúng **đơn vị chỉ mục** (vị trí làm việc, không phải ứng viên) để hết khớp chéo, rồi chứng minh bằng số đo.

| Khái niệm | Áp dụng trong CV Compass |
| --- | --- |
| Retrieve → Rank | Vòng ngoài lọc bằng SQL, vòng trong xếp top 20–30 |
| Precision / Recall | Bí danh, nhóm tương đương tăng độ phủ; lọc cứng tăng độ chính xác |
| Query understanding | Autocomplete + tra danh mục cụm dài nhất → chip |
| Entity resolution / taxonomy | Masan, Masan Group, công ty con về cùng thực thể có quan hệ cha–con |
| Hybrid search | Khớp theo chữ + theo nghĩa bổ sung, không thay thế nhau |
| Read model (tư tưởng CQRS) | Chỉ mục tính sẵn tách khỏi dữ liệu gốc |
| Missing ≠ negative | Dữ liệu thiếu → nhóm "Chưa rõ", không loại |
| Explainability | Lý do khớp trỏ đúng vị trí + đoạn trích nguyên văn |
| Đo offline | Precision@10, Recall@50, nDCG@10 trên bộ câu hỏi chuẩn |

Mẫu STAR: "Search ban đầu gom theo ứng viên nên khớp chéo. Tôi đổi sang khớp cấp vị trí, thêm xếp hạng theo mức khớp và nhóm Chưa rõ, đo bằng bộ gold: Precision@10 từ X lên Y." (X, Y lấy sau khi đo thật.)

## Câu hỏi mở

- Địa điểm theo vị trí làm việc cần thêm vào bước trích xuất (prompt, kiểm evidence, cột DB, chạy lại) — làm trong phase nào?
- Phân loại sản phẩm ("mì gói" → "Omachi") làm khi nào?
- Phân quyền chi tiết: chủ dự án mô tả sau phase search.
- Pháp lý lọc giới tính/năm sinh và DPIA: có hỏi luật sư trước khi vận hành thật không?
