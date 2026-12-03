# ADR-0002 — Search v2: bộ lọc giới tính và năm sinh

Trạng thái: Đã duyệt (chủ dự án, 02/12/2026)

## Bối cảnh

[ADR-0001](ADR-0001-search-normalization.md) mục 6 ghi "Không lọc theo giới tính hoặc tuổi".
Mẫu tìm kiếm của khách hàng cần hai bộ lọc này. ADR này chỉ thay câu đó trong ADR-0001,
các phần khác của ADR-0001 giữ nguyên. Thiết kế: [Search v2](../search/search-v2-design.md).

## Quyết định

- Giá trị giới tính/ngày sinh do HR sửa được dùng cho bộ lọc (chủ dự án duyệt 02/12/2026).
- Giới tính và năm sinh được dùng làm BỘ LỌC do HR chủ động chọn trong search. KHÔNG dùng để
  tính điểm hoặc xếp hạng, KHÔNG gửi cho AI khi AI xếp hạng/đánh giá ứng viên.
- Không suy đoán: giới tính chỉ lấy khi CV ghi rõ (không suy từ tên, ảnh); năm sinh chỉ lấy từ
  ngày sinh trên CV (CV chỉ ghi tuổi → không xác định). Thiếu dữ liệu → nhóm "Chưa rõ",
  không loại ứng viên.
- Không ghi nhật ký người dùng bộ lọc này (quyết định chủ dự án).
- Dữ liệu nhạy cảm khác (sức khỏe, tôn giáo, dân tộc, tình trạng hôn nhân, ảnh) vẫn KHÔNG dùng
  để lọc hoặc xếp hạng.

## Hệ quả

- API D4a không đổi: vẫn không lọc giới tính/tuổi. Chỉ API search v2 có hai bộ lọc này.
- `search-api.md` được cập nhật khi API v2 có mặt.
- Câu hỏi pháp lý (Bộ luật Lao động 2019 Điều 8, DPIA) vẫn mở, xem
  [phân tích](../search/search-v2-analysis.md).
