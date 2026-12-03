# Runbook Search v2

Chủ dự án thực hiện thao tác trên môi trường thật. Nguồn hợp đồng:
[API](search-api.md), [thiết kế §9–10](search-v2-design.md#9-cập-nhật-chỉ-mục-và-vận-hành),
[bộ đo và trạng thái gate](search-v2-eval.md#s6--so-sánh-và-gate).

## Chuẩn bị và bật

1. Giữ `CV_SEARCH_V2_ENABLED=false` (mặc định). Kiểm tra schema/migration hiện có đã được
   áp dụng đúng quy trình của chủ dự án. Không sửa Flyway đã áp dụng.
2. Chủ dự án đăng nhập tài khoản ADMIN, lấy token tại `GET /api/auth/csrf`, gọi
   `POST /api/admin/search/rebuild` cùng cookie session và header `X-XSRF-TOKEN`.
   Chờ HTTP hoàn tất; kiểm tra số `rebuilt`, `failed` và xử lý mọi lỗi trước khi tiếp tục.
   Lần này dựng lại cả `CANDIDATE_INDEX`/`EXPERIENCE_INDEX`; khi cờ false chưa refresh gợi ý.
3. Chỉ sau khi các gate chất lượng/hiệu năng được xác nhận, đặt `CV_SEARCH_V2_ENABLED=true`
   và khởi động lại app theo quy trình vận hành. Cờ này được đọc lúc tạo bean, không phải
   công tắc thay đổi ngay trong tiến trình. API D4a vẫn hoạt động.
4. Làm mới gợi ý: đợi lịch `CV_SEARCH_V2_SUGGESTIONS_REFRESH_CRON` (mặc định mỗi 15 phút),
   hoặc ADMIN gọi lại `/api/admin/search/rebuild` sau khi cờ đã bật. Lần rebuild này gọi
   refresh gợi ý ở cuối. Không có endpoint refresh gợi ý độc lập. Rebuild thành công chưa
   chứng minh refresh thành công: kiểm tra log refresh riêng, rồi thử prefix/fuzzy.
5. Kiểm tra `/search`, `GET /api/candidates/search/v2/options`, tìm bằng chip và gợi ý,
   nhóm EXACT/EQUIVALENT/UNKNOWN, phân trang và evidence bằng tài khoản người dùng thường.

Đăng nhập HTTP dùng `GET /api/auth/csrf` → `POST /api/auth/login` form username/password
với cookie + token → lấy lại CSRF sau login. Không đưa mật khẩu/token vào URL, lịch sử
lệnh, log hoặc tài liệu bàn giao.

## Theo dõi và làm mới

Theo dõi số request/lỗi, p50/p95 của tìm và gợi ý qua hệ thống số liệu vận hành hiện có;
script bên dưới cho số tổng hợp của bộ câu hỏi. Backend hiện chưa log latency cho từng
request v2; không bật body/query logging để bù. Log `Suggestions refresh` có `rows`,
`elapsedMs`, `skipped`; nếu `skipped=true`, một lần refresh khác đang giữ khóa,
kiểm tra lần hoàn tất kế tiếp. Rebuild trả số `rebuilt`/`failed`; xem lỗi theo mã/lớp lỗi,
không sao chép dòng có ID ứng viên vào báo cáo công khai.

Sau khi đổi danh mục/bí danh/tập đoàn mẹ, đợi lịch refresh hoặc chạy rebuild như trên.
HR sửa/publish dựng lại chỉ mục ứng viên qua listener; lịch đêm đối soát hiện có bù lỗi
cập nhật. Không tạo job/hạ tầng mới. Không bật SQL parameter logging, không ghi câu tìm,
tên/ID hồ sơ, SĐT, email, nội dung CV hoặc response body trong báo cáo đo.

## Tắt và quay lại D4a

Đặt `CV_SEARCH_V2_ENABLED=false`, khởi động lại app. Endpoint v2 trả 404; UI dùng đường
D4a theo cơ chế hiện có. Kiểm tra tìm D4a và truy cập `/search` bằng người dùng thường.
Giữ nguyên dữ liệu nguồn và chỉ mục; không xóa CV/PDF, raw extraction hoặc bảng để rollback.
Ghi lại số tổng hợp, phiên bản app và bộ tham số, không ghi dữ liệu người tìm/ứng viên.

## Đo qua HTTP trên dữ liệu do chủ dự án quản lý

Script [search-v2-measure.py](../../scripts/search-v2-measure.py) dùng Python stdlib,
chỉ đọc API tìm kiếm và đăng nhập; không gọi rebuild hay sửa hồ sơ. Chạy trong môi trường
riêng của chủ dự án, nơi được phép truy cập dữ liệu, với tài khoản USER/ADMIN hiện có.
URL phải là app được phép truy cập (HTTPS; HTTP chỉ cho loopback). Script không theo redirect,
không dùng proxy từ môi trường, không gửi dữ liệu đến dịch vụ khác và không tắt kiểm tra TLS.

```powershell
py -3.14 scripts/search-v2-measure.py --help
py -3.14 scripts/search-v2-measure.py --url https://app.example.invalid --user <user> --questions <private-file.json>
```

Mật khẩu nhập qua `getpass`; hoặc dùng `--password-env <tên-biến>` do chủ dự án đặt
trong môi trường riêng. Không có tham số nhận giá trị mật khẩu trực tiếp. File câu hỏi
để ngoài repo/artifact công khai. Không dùng CV thật trong unit test.

File là mảng câu giống cấu trúc `search-quality/questions.json`: giữ `id`, `text`,
`relevant`, `crossTraps`; có thể giữ `criteria`/`judgment` để chủ dự án đọc. Bổ sung
`d4a` là map tham số GET và `v2` là body DSL đã đối chiếu API với **ID thật**.
Script dùng hai request tường minh vì key fixture không phải catalog ID, tỉnh cũ và
mã tỉnh mới khác nhau, D4a cần tên chức danh và không hỗ trợ mọi bộ lọc v2.
Không tự đoán tên hay bỏ tiêu chí âm thầm. `criteria`/`text` không được gửi tới parser/AI.
Ví dụ hoàn toàn giả, thay bằng request và nhãn của chủ dự án:

```json
[
  {
    "id": "OWNER01",
    "text": "Câu do chủ dự án quản lý",
    "d4a": {"title": "Synthetic Title", "companyId": 101},
    "v2": {
      "position": {
        "titles": {"ids": [201], "equivalent": true},
        "companies": {"ids": [101], "includeGroup": true}
      }
    },
    "relevant": {"301": 2, "302": 1},
    "crossTraps": ["303"]
  }
]
```

Nhãn 2 = rất đúng, 1 = chấp nhận; ứng viên không có trong relevant được coi là 0.
ID trong relevant/crossTraps là chuỗi số của ứng viên. Bỏ `crossTraps` nếu chưa có nhãn
bẫy: output `cross=null`, không được coi là 0. Mảng rỗng nghĩa là đã xác nhận không có bẫy.
Danh sách nhãn phải đủ cho bộ đo, cùng dữ liệu/snapshot và cùng câu cho hai engine.
Với core/all, chủ dự án tạo hai file riêng theo tiêu chí core trong tài liệu bộ đo.
Không chỉnh nhãn theo kết quả để thắng baseline.

Mặc định 10 lượt (`--runs`), đổi thứ tự D4a/v2 xen kẽ. Script ép limit=30, đo trang đầu,
không nhận cursor. In một JSON duy nhất gồm số câu/lượt, P@10 (mẫu số luôn 10), nDCG@10
(gain = 2^nhãn − 1), R@30, cross (tổng qua câu rồi trung bình qua lượt), p50/p95 ms
(nearest-rank; gồm HTTP, không gồm login). Không in tên, ID, nội dung câu hoặc body.
Lỗi trả mã thoát 1 và `MEASUREMENT_FAILED`; không in exception/URL. Đọc request/nhãn
trong môi trường riêng để chẩn đoán. D4a dùng GET nên câu tìm có thể nằm trong access log
của app/proxy: chủ dự án cấu hình ẩn query string trước khi đo.

Unit test với HTTP server giả:
`py -3.14 -m unittest discover -s scripts/tests -p test_search_v2_measure.py`.
Đo hiệu năng 100k và kiểm chứng chất lượng theo [eval](search-v2-eval.md#hiệu-năng-100k--opt-in).

## Giới hạn và checklist trước khi mở cho người dùng

Sản phẩm/ngôn ngữ thực tế phụ thuộc V3 D2/D3/F đã ghi dữ liệu và OCR lại; không suy rằng
bảng tồn tại là đã có dữ liệu. Thiếu sản phẩm/bộ lọc đi vào Chưa rõ theo luật hiện có.
Địa điểm theo vị trí chưa trích: hiện chỉ dùng địa chỉ hiện tại, không có thì Chưa rõ.
Độ chính xác bộ giả không chứng minh độ chính xác dữ liệu thật; 100k tổng hợp không mô phỏng
mọi phân bố dữ liệu hay tải đồng thời.

- [ ] Chất lượng: cả core/all đạt ba chỉ số so D4a, cross=0; lưu số tổng hợp và tham số.
- [ ] Đã giải thích từng mã câu core giảm nDCG; không thay nhãn/fixture để đạt.
- [ ] 100k opt-in đạt search p95 < 1 s, suggest p95 < 150 ms; lưu cấu hình máy/DB và số đo.
- [ ] Python unittest, backend affected/Spotless, full gate và reviewer Mức 3 được xác nhận.
- [ ] Admin rebuild hoàn tất, failed=0; gợi ý refresh thành công và không còn chờ khóa.
- [ ] Đã kiểm tra trạng thái dữ liệu V3, nhóm Chưa rõ, evidence, session/CSRF và rollback D4a.
- [ ] Access log không lưu query/body nhạy cảm; file nhãn thật nằm riêng, chỉ chia sẻ số tổng hợp.
- [ ] Chủ dự án xác nhận mở cho người dùng. Chất lượng đã đạt trên dữ liệu giả (xem search-v2-eval.md); hiệu năng 100k và dữ liệu thật chưa đo.
