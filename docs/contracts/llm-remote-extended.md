# Hợp đồng remote LLM extended — engine 2.0

Phạm vi slice B của P-V3, chủ dự án duyệt 30/11/2026:
[brief](../specs/p-v3-structured-data-brief.md), [plan §2 và U4/U5](../specs/p-v3-plan.md).
Backend nhận và lưu dữ liệu mở rộng; việc publish extended thuộc slice D3.
Protocol vẫn là `cv-compass.llm-mapping/1.0`, endpoint và quy tắc lease/retry giữ nguyên.

## Engine và cấu hình

Claim có `engineVersions` là mảng đúng một chuỗi: `llm-extraction/1.0` hoặc
`llm-extraction/2.0`. Backend chỉ cấp job có engine khớp và cấu hình có
`engineCompatibility` khớp engine của job. Hai engine đều chạy remote.
Input, heartbeat, failure, reaper remote và idempotency dùng cùng quy tắc hiện có.

Engine 2.0 dùng config `schemaVersion: 5`, record `LlmExtractionV2Definition`.
Các khóa gốc chính xác: `schemaVersion, engineCompatibility, revision, fields, other, extended`.
`fields` và `other` có cùng cấu trúc/validation như config v4; revision đăng ký phải khớp revision trong body.
JSON có khóa trùng hoặc dữ liệu thừa sau object bị từ chối.

Resource [llm-extraction-config-v2.json](../../backend/src/main/resources/mapping/llm-extraction-config-v2.json)
có revision `llm-extraction-v2-r1`; `fields`/`other` sao nguyên từ resource v1.
`extended` bắt buộc có đúng năm khóa dưới đây, mỗi giá trị đúng hai khóa
`enabled` (boolean), `maxItems` (số nguyên 0..300).

| Khóa | enabled mặc định | maxItems mặc định |
| --- | --- | --- |
| products | true | 200 |
| skills | true | 100 |
| education | true | 30 |
| languages | true | 30 |
| certificates | true | 30 |

Config v4/engine 1.0 và envelope schema 3 giữ nguyên.

## Body result

Engine 1.0 nhận đúng bảy khóa cũ: `protocol, inputSha256, personal, experiences, other, issues, provenance`.
Engine 2.0 nhận đúng bảy khóa này cộng `extended`; `extended` có đúng năm khóa trong bảng trên,
đều là mảng, trần cứng 300 phần tử mỗi mảng. Lõi personal/experiences/other, kiểm tra input hash,
provenance, incomplete/reason và quality dùng chung verifier với engine 1.0.
Các giới hạn JSON hiện có vẫn áp dụng: chuỗi tối đa 2000 code point, độ sâu tối đa 32,
không khóa trùng và không dữ liệu thừa sau body.

| Mảng | Khóa chính xác của từng mục | Điều kiện |
| --- | --- | --- |
| products | experience, name, client, domain, evidence | experience là số nguyên; name là chuỗi không trắng; client/domain là chuỗi hoặc null |
| skills | name, evidence | name là chuỗi không trắng |
| education | school, degree, major, start, end, evidence | các giá trị chuỗi hoặc null; cần school hoặc degree; giá trị khác null không được trắng |
| languages | language, level, evidence | language là chuỗi không trắng; level là chuỗi hoặc null |
| certificates | name, issuer, year, evidence | name là chuỗi không trắng; issuer/year là chuỗi hoặc null |

`evidence` là object có đúng khóa của các giá trị khác null, ngoại trừ `experience` và `domain`.
Mỗi span có đúng `{page, start, end, text}`: ba số nguyên và một chuỗi.
Offsets `[start,end)` tính theo Unicode code point trên raw text của trang, không theo UTF-16.
`text` phải bằng chính xác đoạn raw text tại offsets; mọi giá trị nguyên văn
`name/client/school/degree/major/language/level/issuer/year` phải bằng evidence sau gộp khoảng trắng
bằng helper hiện có. Không suy diễn hay chuẩn hóa nội dung để vượt kiểm tra này.

Ngày học vấn dùng evidence kiểm raw text theo offsets, không đòi chuỗi ngày chuẩn hóa bằng text của span
(giống period của experiences). `start/end` là `YYYY` hoặc `YYYY-MM`, năm 1950..2100;
khi đủ hai đầu, `start.earliest <= end.latest`. Năm chứng chỉ là đúng bốn chữ số ASCII,
1950..2100, vẫn phải có evidence nguyên văn; envelope lưu năm dưới dạng Integer.

Domain đi qua `DomainLabels.parse`: nhãn bảng domain v0 hoặc dạng `Khác: <nhãn>`;
nhãn tùy chọn tối đa 40 code point và một dòng. Parser xử lý NFC, khoảng trắng ngoài cùng
và nhãn đã biết theo bảng dùng chung. Domain null cho ba trường domain null.
Domain không parse được làm cả `domainRaw/domainCode/domainOtherLabel` thành null,
thêm `PRODUCT_DOMAIN_INVALID` và giữ sản phẩm.

`experience` là chỉ số bắt đầu từ 0 trong mảng experiences cùng body.
Backend kiểm chỉ số trên số dòng experiences sau verify; ngoài phạm vi hoặc experiences bị tắt
thì bỏ sản phẩm và thêm `PRODUCT_EXPERIENCE_UNLINKED`. Không khớp bằng tên công ty/chức danh.
Chỉ số hợp lệ trở thành `experienceLocalId = "llm-" + (experience + 1)`.
Sai kiểu JSON của chỉ số (kể cả số thập phân) là lỗi cấu trúc.

## Xử lý lỗi và issue

Sai cấu trúc (không phải array/object, thiếu/thừa khóa, sai kiểu JSON kể cả trong evidence,
hoặc mảng vượt 300) trả HTTP 422 `INVALID_RESULT` cho cả kết quả.
Kiểm cấu trúc áp dụng cả mảng bị tắt hoặc vượt giới hạn cấu hình.
Lỗi giá trị được xử lý riêng từng mục, giữ thứ tự các mục hợp lệ.
Riêng education có đủ khóa nhưng cả `school` và `degree` đều null là lỗi giá trị:
bỏ mục đó và thêm `EXTENDED_VALUE_INVALID`, không trả 422 cho cả kết quả.
Thiếu khóa `school` hoặc `degree` vẫn là lỗi cấu trúc.

Khi đã giữ đủ `maxItems` mục hợp lệ của một mảng, backend không kiểm giá trị phần đuôi nữa.
Các mục bị cắt không sinh `EXTENDED_*_INVALID`, `PRODUCT_DOMAIN_INVALID` hay
`PRODUCT_EXPERIENCE_UNLINKED`; issue giá trị chỉ thuộc mục được giữ hoặc mục bị loại trước khi đủ hạn mức.
Phần đuôi vẫn phải đúng cấu trúc, nếu sai thì cả kết quả trả 422 `INVALID_RESULT`.
Nếu có phần đuôi, thêm đúng một `EXTENDED_TRUNCATED` cho mảng đó, kể cả `maxItems=0`;
không cần kiểm phần đuôi có hợp lệ về giá trị hay không.

| Mã server | Hành vi |
| --- | --- |
| EXTENDED_EVIDENCE_INVALID | Bỏ mục khi helper evidence báo INVALID_EVIDENCE |
| EXTENDED_DATE_INVALID | Bỏ mục khi ngày, thứ tự ngày hoặc năm chứng chỉ sai |
| EXTENDED_VALUE_INVALID | Bỏ mục khi giá trị khác sai, ví dụ chuỗi trắng hoặc thiếu school và degree |
| PRODUCT_EXPERIENCE_UNLINKED | Bỏ sản phẩm không có liên kết experience hợp lệ |
| PRODUCT_DOMAIN_INVALID | Chỉ bỏ domain, giữ sản phẩm |
| FIELD_DISABLED | Bỏ toàn bộ mảng khi enabled=false, kể cả mảng rỗng |
| EXTENDED_TRUNCATED | Giữ maxItems mục hợp lệ đầu tiên; thêm một issue nếu còn mục phía sau, không kiểm giá trị phần đuôi |

Issue server có `field` là tên mảng, `evidence: []`.
Worker không được gửi bất kỳ mã server nào ở trên (kể cả `FIELD_DISABLED`).
Issue worker có đúng `{code, field}` như cũ; engine 2.0 cho phép field thêm
`products, skills, education, languages, certificates`; engine 1.0 giữ tập field cũ.
Các mã server mới cũng dùng được làm điều kiện remap.

## Envelope schema 4

`ExtendedMappingResult` giữ nguyên tên/thứ tự các trường envelope 3 rồi thêm `extended`:
`schemaVersion, extractionId, ocrSchemaVersion, configId, configRevision, engineVersion, quality,
incompleteSource, reason, values, inputSha256, documentId, profileRevision, rulesRevision,
taxonomyRevision, experiences, issues, personalInfo, extended`.
`schemaVersion=4`, `engineVersion=llm-extraction/2.0`; personal fields và gender có cùng bất biến như schema 3.

| Mảng envelope extended | Trường |
| --- | --- |
| products | experienceLocalId, name, client, domainRaw, domainCode, domainOtherLabel, evidence |
| skills | name, evidence |
| education | school, degree, major, start, end, evidence |
| languages | language, level, evidence |
| certificates | name, issuer, year, evidence |

`start/end` là `PartialDate` hoặc null, `year` là Integer hoặc null.
Các list bất biến giữ thứ tự; evidence là map sắp khóa bằng TreeMap,
giá trị `{extractionId,page,start,end,text}`. Backend sở hữu extractionId và localId.
Digest dùng canonical serialization hiện có. `RESULTS.SCHEMA_VERSION` lấy từ envelope.
`CompletedMappings` chấp nhận schema 4/engine 2.0 với khả năng publish lõi như schema 3;
chưa ghi extended vào hồ sơ ở slice này. Không log body hoặc nội dung trích xuất.

### Ngân sách kích thước

`cv.mapping.remote.max-result-bytes` mặc định là **1 MiB = 1 048 576 byte**,
áp dụng cho body nhận và cả envelope canonical UTF-8 sau verify.
Các `maxItems` mặc định là giới hạn số mục, không bảo đảm envelope vừa ngân sách byte.
Ước lượng bảo thủ khi mỗi chuỗi có thể tới 2000 code point, tính cả bản sao trong evidence:

| Phần extended | Số ô chuỗi dài tối đa dùng để ước lượng |
| --- | --- |
| products (200) | 200 × 5 = 1000: name/client và evidence của chúng, domainRaw |
| skills (100) | 100 × 2 = 200: name và evidence |
| education (30) | 30 × 8 = 240: school/degree/major và evidence, thêm hai evidence ngày |
| languages (30) | 30 × 4 = 120: language/level và evidence |
| certificates (30) | 30 × 5 = 150: name/issuer và evidence, thêm evidence year |

Tổng 1710 ô × 2000 = **3 420 000 code point**, tương đương khoảng **13,1 MiB**
nếu mỗi code point chiếm 4 byte UTF-8, chưa kể JSON escaping, domainCode/domainOtherLabel và metadata.
Đây là ước lượng trần bảo thủ, không phải kích thước của một hồ sơ thông thường:
ngày/năm đã chuẩn hóa ngắn hơn, domain chỉ nhận nhãn hợp lệ, nhiều trường có thể null.
Tính thêm lõi tối đa 50 experiences, 20 other, personalInfo cùng evidence lặp lại,
lấy dư `50 × 8 + 20 × 3 + 7 × (2 + 8 + 2 × 8) = 642` ô chuỗi dài cho lõi
(personal tính raw/normalized, tối đa 8 span và hai issue chứa lại các span),
ước lượng văn bản của toàn envelope khoảng **18 MiB** trước escaping/metadata.
Một ngân sách cực kỳ bảo thủ có thể tới khoảng **55 MiB** khi dự phòng tới 12 byte/code point
cho JSON Unicode escape và dư cho khóa, số, dấu câu, issue/metadata.
Các con số này nhằm chỉ rõ trần lý thuyết lớn hơn nhiều so với 1 MiB; không nới giới hạn hoặc mặc định.

Vượt giới hạn ở body nhận hoặc envelope sau verify trả **HTTP 413 `RESULT_TOO_LARGE` cho toàn bộ
kết quả của attempt**. Backend không lưu kết quả từng phần và không tự cắt thêm mục để ép vừa 1 MiB.
Chuỗi ngắn thực tế ở đủ các `maxItems` mặc định được khóa bằng test envelope lớn hợp lệ dưới 1 MiB.

## Ví dụ tổng hợp tự bịa

Giả sử trang 1 có raw text `Mây\nKotlin\n`. `inputSha256` dưới đây minh họa placeholder;
khi gửi thật phải dùng hash nhận từ claim. Body engine 2.0 hợp lệ về cấu trúc:

```json
{
  "protocol": "cv-compass.llm-mapping/1.0",
  "inputSha256": "0000000000000000000000000000000000000000000000000000000000000000",
  "personal": {
    "fullName": null, "email": null, "phone": null, "location": null,
    "summary": null, "gender": null, "dateOfBirth": null
  },
  "experiences": [
    {"title": null, "company": null, "start": null, "end": null, "ongoing": false, "evidence": {}}
  ],
  "other": [],
  "issues": [],
  "provenance": {"model": "synthetic-model", "promptVersion": "synthetic-v1", "workerVersion": "synthetic-v1"},
  "extended": {
    "products": [
      {"experience": 0, "name": "Mây", "client": null, "domain": "Khác: Mô phỏng",
       "evidence": {"name": {"page": 1, "start": 0, "end": 3, "text": "Mây"}}}
    ],
    "skills": [
      {"name": "Kotlin", "evidence": {"name": {"page": 1, "start": 4, "end": 10, "text": "Kotlin"}}}
    ],
    "education": [], "languages": [], "certificates": []
  }
}
```

Sản phẩm trong envelope có `experienceLocalId: "llm-1"`, `domainCode: "OTHER"`,
`domainOtherLabel: "Mô phỏng"`, `domainRaw: "Khác: Mô phỏng"`; evidence được thêm extractionId.
