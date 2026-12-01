# Contract kết quả LLM trên API ứng viên

Phạm vi đã duyệt ngày 14/11/2026: Task 1 + Task 2 của `llm-fix-contract`.
Nguồn: [M11](../../backend/M11.md), DTO backend và schema frontend hiện hành.

`MappingRemoteVerifier` chuyển `cv-compass.llm-mapping/1.0` thành envelope v3.
Kinh nghiệm được publication giữ nguyên trong `data` của profile hoặc proposal.
`data.descriptionRaw` là chuỗi, dùng `""` khi không có mô tả, giống engine 3.x;
`descriptionEvidence` là mảng rỗng trong trường hợp này. Theo quyết định Primary
ngày 14/11/2026, riêng schema đọc frontend của `descriptionRaw` nhận
`string | null | undefined` để tương thích hồ sơ/proposal đã lưu trước sửa.
`null` hợp lệ nghiệp vụ, nghĩa là không có mô tả, tương đương `""`.
Backend tiếp tục sinh chuỗi và không thay engine 3.0–3.5.

Lần publication đầu (version 0, chưa có kinh nghiệm) chèn kinh nghiệm vào profile;
`/proposals` rỗng là đúng. Publication sau tạo proposal, giữ kinh nghiệm hiện hành.
Personal field thiếu có state `NOT_FOUND`; field tắt kèm `FIELD_DISABLED`.
Gender `OTHER` giữ raw, normalized null và issue `GENDER_UNSUPPORTED`.
`other` có giá trị và issue cấp envelope có `field: null` nằm trong mapping ở
extensions/lịch sử; chúng không trở thành issue cấp kinh nghiệm.

## Nhóm kinh nghiệm khi đọc Profile (P-V3 D1)

Phạm vi U3 đã duyệt ngày 30/11/2026: `GET /api/candidates/{id}` giữ nguyên
`experiences` gồm mọi dòng hoạt động và thêm `experienceGroups`:

```json
{
  "representativeId": "00000000-0000-4000-8000-000000000002",
  "sources": [
    {
      "experienceId": "00000000-0000-4000-8000-000000000001",
      "documentId": 1,
      "state": "UNVERIFIED",
      "origin": "MAPPING"
    },
    {
      "experienceId": "00000000-0000-4000-8000-000000000002",
      "documentId": 2,
      "state": "UNVERIFIED",
      "origin": "MAPPING"
    }
  ]
}
```

Đây là một phần tử của mảng; nhóm một dòng vẫn có một source. Công ty và chức
danh: nếu cả hai dòng đã có catalog ID thì ID phải bằng nhau (không fallback tên);
chỉ khi ít nhất một bên chưa có ID mới so `Fold(raw)` khác rỗng. Hai dòng cần có start,
khác tài liệu và khoảng thời gian giao nhau; dòng HR có `documentId: null` chỉ gộp
với dòng có tài liệu, không gộp trực tiếp với dòng `documentId: null` khác. YEAR/MONTH/DAY mở rộng theo earliest/latest; ongoing không có cận trên,
thiếu end không ongoing dùng latest(start). Gộp bắc cầu, giữ giới hạn không chứa
hai dòng có cùng documentId khác null trong một nhóm. Nhóm xếp theo ID nguồn nhỏ
nhất, sources tăng theo ID; thứ tự độc lập thứ tự đầu vào.

Đại diện ưu tiên STATE CONFIRMED/EDITED hoặc ORIGIN USER, rồi importedAt mới nhất
(so sánh instant), documentId lớn hơn, cuối cùng ID nhỏ hơn. `experienceSummary`
và search dùng cùng đại diện; countedIds/skipped chỉ chứa ID đại diện, kể cả khi
HR đặt `countInTotal: false`. Các trường dẫn xuất này không được lưu trong history.
Khoảng thời gian và ongoing dùng cho totals/current company/title lấy nguyên từ đại diện, không hợp các nguồn trong nhóm.
Không đổi dữ liệu nguồn hoặc luồng sửa/publish. Schema Zod hiện hành bỏ qua trường
thừa `experienceGroups`; hiển thị nhóm thuộc slice E2a.

## Evidence nhiều đoạn cho summary

Phạm vi E9 đã duyệt ngày 17/11/2026: engine `llm-extraction/1.0`, protocol
`cv-compass.llm-mapping/1.0` nhận riêng `personal.summary.evidence` là một object
như cũ hoặc mảng từ 1 đến 8 object. Các field personal còn lại chỉ nhận một
object; gửi mảng bị từ chối với HTTP 422 `INVALID_EVIDENCE`.

Mỗi đoạn có `page`, `start`, `end`, `text`; offset là code point Unicode trong
raw OCR của trang, khoảng `[start, end)`, và `text` phải khớp nguyên văn.
Các đoạn trong mảng theo thứ tự `(page, start)` tăng dần, không chồng nhau;
cùng trang phải có `previous.end <= next.start`, cho phép hai đoạn liền nhau.
`value` không blank và phải bằng `String.join(" ", texts)` sau khi cả hai phía
thay `(?U)\s+` bằng một khoảng trắng rồi `strip`. Sai số lượng, thứ tự,
chồng lấn hoặc giá trị nối bị từ chối với HTTP 422 `INVALID_EVIDENCE`.
Summary có thể nối qua trang hoặc nhiều mục, gồm Career Objective/Định hướng.
Envelope v3 lưu đủ danh sách trong `personalInfo.summary.evidence`; publication
giữ giá trị và toàn bộ evidence trong metadata personal của profile/proposal.

## Fixture và kiểm chứng

Fixture tại [frontend/tests/fixtures/llm-remote](../../frontend/tests/fixtures/llm-remote/)
được sinh bằng serialization Java từ verifier, publication, query và revision thật
trong `LlmRemoteSerializationTests` (repository giả, không cần DB).
`MappingRemoteIntegrationTests.remoteHttpPublicationMatchesFrontendFixturesForInitialAndExistingProfile`
đi qua MockMvc với security filter chain thật (claim/result có Bearer + lease, GET có session/CSRF), verifier, DB, publication và ba GET API
có session thật; so sánh toàn bộ JSON đã chuẩn hóa với cùng fixture. Lệch là FAIL,
không tự cập nhật fixture được track.

Chuẩn hóa ID số, UUID, timestamp, input hash và profile revision biến động;
sắp xếp kinh nghiệm/proposal theo `data.localId` và loại proposal, skipped theo reason
để loại thứ tự UUID ngẫu nhiên. Ngày nhập nguồn được cố định trước publication để
giữ phép tính kỳ ongoing xác định. Không loại bỏ trường dữ liệu nào.

Các fixture bao phủ kỳ hoàn chỉnh, ongoing, thiếu end, chỉ title, dòng không có
period/evidence, nhiều kinh nghiệm, personal thiếu/tắt, gender OTHER, `other` và
issue cấp envelope. `before-fix-profile.json` là output backend trước sửa, giữ riêng
để test tương thích dữ liệu đã lưu: schema thật hiện parse được profile và proposal
dùng cùng dữ liệu kinh nghiệm có mô tả null. Trước quyết định tương thích, schema
từ chối tại `experiences.0.data.descriptionRaw` đến
`experiences.4.data.descriptionRaw` với mã `invalid_type`; proposal bị
`invalid_union` tại chỉ số 0–4, lỗi con `<index>.data.descriptionRaw` /
`invalid_type` của nhánh EXPERIENCE. Các fixture backend sau sửa vẫn được kiểm tra
không chứa `descriptionRaw: null`, kể cả trong extensions và lịch sử.

Từ `backend/`, chạy:

```powershell
.\gradlew.bat test --offline --tests "*LlmRemoteSerializationTests"
.\gradlew.bat test --offline --tests "*MappingRemoteIntegrationTests.remoteHttpPublicationMatchesFrontendFixturesForInitialAndExistingProfile"
```

Test ghi JSON thật đã chuẩn hóa vào `backend/build/llm-remote-fixtures/` trước khi
so sánh. Khi chủ động đổi contract đã duyệt, xem diff output này rồi cập nhật sáu
fixture initial/subsequent từ output backend; giữ nguyên fixture trước sửa.
Chạy lại cả hai test backend và `npm.cmd run check` từ `frontend/`.
Test integration cần `TEST_DB_*` trỏ vào PostgreSQL test cô lập.

## Chẩn đoán frontend

`decode` ghi một dòng `[contract]` trong cả dev và build thường. JSON hợp lệ nhưng
sai schema chỉ ghi endpoint chuẩn hóa cùng tối đa 20 cặp `{path, code}`. Chỉ số
mảng giữ nguyên; segment chuỗi ngoài `^[A-Za-z0-9_]{1,64}$` thành `?`.
Endpoint chỉ còn path, ID số thành `:id`, segment ngoài `^[A-Za-z_]{1,64}$` (kể cả UUID, `v1`) thành `?`, bỏ query và fragment; không ghi origin.
JSON không parse được chỉ ghi `[contract] INVALID_JSON`; schema tự ném lỗi ghi `[contract] PARSE_ERROR`.
Không ghi message Zod, body, input, received hoặc giá trị payload.

## Quyết định tương thích dữ liệu đã lưu

Chủ dự án đã có hồ sơ/proposal với `data.descriptionRaw = null` trong DB local từ
bản verifier trước sửa. Validator backend chỉ áp cho dữ liệu người dùng gửi; form
tiếp tục gửi chuỗi. Lỗi tương thích chỉ ở đường đọc, nên quyết định đã chốt là
cho phép null riêng ở trường mô tả của schema đọc frontend, không migration và
không sửa `candidate/**` production.

Phần hiển thị mô tả coi null là rỗng. Form sửa dùng `?? ""` khi khởi tạo state và
gửi `descriptionRaw` luôn là chuỗi. Test render đi qua đọc profile cũ, mở form có
ô mô tả rỗng và lưu chuỗi rỗng. Test chẩn đoán `[contract]` tiếp tục dùng lỗi kiểu,
enum và literal khác để xác nhận path/code và không lộ giá trị payload.
