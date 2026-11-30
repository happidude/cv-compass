# Gold `experience-gold/3` — quy ước (chủ dự án chốt 28/11/2026)

Gold lưu ngoài repo, không commit. Mỗi file v3 có thể kèm bản v2 rút gọn để bench cũ chạy được.

## Cấu trúc
```json
{
  "schemaVersion": "experience-gold/3",
  "status": "DRAFT|CONFIRMED",
  "personal": {"fullName": null, "gender": null, "location": null, "dateOfBirth": null},
  "experiences": [{"company": null, "companyLocation": null, "start": null, "end": null, "ongoing": false,
     "positions": [{"title": null, "start": null, "end": null, "ongoing": false,
        "products": [{"name": "...", "client": null, "domain": "..."}]}]}],
  "skills": ["..."],
  "education": [{"school": null, "degree": null, "major": null, "start": null, "end": null}],
  "languages": [{"language": "...", "level": null}],
  "certificates": [{"name": "...", "issuer": null, "year": null}]
}
```
Không có giá trị → null; không có mục → []. Ngày: YYYY hoặc YYYY-MM (dateOfBirth có thể YYYY-MM-DD).

## Quy ước
- personal/experiences: giữ quy ước gold v2 (19/11): giữ danh xưng; tập đoàn mẹ trong ngoặc; gộp bảng tóm tắt + phần chi tiết; vị trí liền nhau cùng công ty gộp; "A → B" tách vị trí.
- products: mọi sản phẩm/hệ thống/dự án/thương hiệu ứng viên trực tiếp làm trong vị trí đó (kể cả trong mô tả), giữ chữ như CV, càng đầy đủ càng tốt. client = khách hàng/đối tác nếu CV ghi ("Dự án X cho khách hàng Y" → name X, client Y). Không coi tên khách hàng hay công cụ nội bộ chung chung là sản phẩm. domain = đúng 1 nhãn trong bảng domain v0.
- skills: chỉ từ mục Kỹ năng; tách theo dấu phẩy/gạch đầu dòng; giữ chữ như CV; bỏ trùng; ngoại ngữ chuyển sang languages.
- education: chỉ bằng chính quy (trung cấp → tiến sĩ); khóa ngắn hạn → certificates.
- languages: level giữ như CV (vd "IELTS 7.0", "Thành thạo"); điểm thi ngoại ngữ chỉ ở đây.
- certificates: chứng chỉ + khóa ngắn hạn; issuer, year nếu CV ghi.

## Bảng domain v0
Ngân hàng; Fintech / Thanh toán / Ví điện tử; Bảo hiểm; Chứng khoán / Đầu tư; TMĐT / Bán lẻ; Logistics / Vận tải / Chuỗi cung ứng; ERP / Quản trị doanh nghiệp; CRM / Bán hàng / Marketing; HRM / Nhân sự; Giáo dục / EdTech; Y tế / HealthTech; Dược phẩm / Thiết bị y tế; FMCG / Hàng tiêu dùng; Thực phẩm & Đồ uống; Nông nghiệp / Thức ăn chăn nuôi; Sản xuất công nghiệp; Xây dựng / Bất động sản; Năng lượng / Dầu khí; Viễn thông; Truyền thông / Giải trí / Game; Du lịch / Khách sạn / Hàng không; Ô tô / Xe máy; Chính phủ / Dịch vụ công; An ninh mạng; Hạ tầng / Cloud / DevOps; Dữ liệu / AI; Khác: <nhãn đề xuất>.
