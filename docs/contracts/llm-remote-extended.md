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

| Mã server | Hành vi |
| --- | --- |
| EXTENDED_EVIDENCE_INVALID | Bỏ mục khi helper evidence báo INVALID_EVIDENCE |
| EXTENDED_DATE_INVALID | Bỏ mục khi ngày, thứ tự ngày hoặc năm chứng chỉ sai |
| EXTENDED_VALUE_INVALID | Bỏ mục khi giá trị khác sai, ví dụ chuỗi trắng hoặc thiếu school và degree |
| PRODUCT_EXPERIENCE_UNLINKED | Bỏ sản phẩm không có liên kết experience hợp lệ |
| PRODUCT_DOMAIN_INVALID | Chỉ bỏ domain, giữ sản phẩm |
| FIELD_DISABLED | Bỏ toàn bộ mảng khi enabled=false, kể cả mảng rỗng |
| EXTENDED_TRUNCATED | Giữ maxItems mục hợp lệ đầu tiên; thêm một issue nếu còn mục hợp lệ vượt giới hạn |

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
