# Hợp đồng remote LLM template — engine 3.0

Phạm vi slice TF-07, [plan TF](../specs/tf-plan.md) §1, §3.3, §9 (duyệt 10/12/2026).
Backend nhận và lưu các trường theo template client; việc publish thuộc slice 11.
Protocol vẫn là `cv-compass.llm-mapping/1.0`; endpoint, lease/retry, idempotency giữ nguyên.

## Engine và cấu hình

Claim `engineVersions` là mảng đúng một chuỗi: `llm-extraction/1.0`, `2.0` hoặc `3.0`.
Job engine 3.0 chỉ được cấp khi cấu hình có `engineCompatibility` khớp (config `schemaVersion: 6`).
Input của engine 3.0 thêm `pages[].links`; engine 1.0/2.0 giữ nguyên byte.

Config v6 (`LlmExtractionV3Definition`) có đúng các khóa gốc
`schemaVersion, engineCompatibility, revision, fields, other, extended, template`; sáu khóa đầu
giống config v5. `template` có đúng sáu khóa, mỗi khóa đúng `enabled` (boolean) và `maxItems` (số nguyên 0..300):

| Khóa | enabled | maxItems |
| --- | --- | --- |
| objective, hometown, salary | true | 0 (bỏ qua) |
| references | true | 10 |
| achievements | true | 50 |
| links | true | 30 |

Resource: [llm-extraction-config-v3.json](../../backend/src/main/resources/mapping/llm-extraction-config-v3.json),
revision `llm-extraction-v3-r1`. Khóa trùng hoặc dữ liệu thừa bị từ chối.

## Body result

Engine 3.0 nhận đúng tám khóa của engine 2.0 cộng `template`. `verifyCore` và `verifyExtended` dùng lại
không đổi (cùng payload bỏ `template` cho kết quả lõi/extended giống hệt engine 2.0).
`template` có đúng các khóa `objective, hometown, references, referencesOnRequest, achievements, salary, links`:

- `objective`: null hoặc `{value, evidence: [span...]}`; 1..8 span theo thứ tự, gộp khoảng trắng bằng value, value ≤ 6000 code point.
- `hometown`: null hoặc `{value, evidence: span}`; value = evidence sau gộp khoảng trắng.
- `references[]`: `{name, title, company, relation, email, phone, span, evidence}`; các giá trị là chuỗi hoặc null,
  `evidence` có đúng khóa của giá trị khác null, mỗi giá trị = evidence sau gộp khoảng trắng.
  `email`/`phone` phải có evidence nằm trong `span` và qua `PersonalInfoValidation`.
- `referencesOnRequest`: null hoặc `{evidence: span}` (thuộc cấu hình `references`).
- `achievements[]`: `{kind, name, organization, year, evidence}`; kind ∈ `ACHIEVEMENT|TRAINING`; year `YYYY` 1950..2100.
- `salary`: `{current, expected}`, mỗi phần null hoặc `{value, evidence: span}`.
- `links[]`: `{url, source, evidence}`. `TEXT`: evidence là span đúng offset, url = text sau khi bỏ dấu câu cuối.
  `ANNOTATION`: evidence `{page, index}` phải tồn tại trong `pages[].links` của claim input và url = uri đó.
  Chỉ http(s) (hoặc không scheme, chuẩn hóa lúc publish); scheme khác bị bỏ với `LINK_INVALID`.

Quy tắc link: dấu câu cuối bị bỏ khi so khớp url TEXT là tập `. , ; : ! ? ) ] } > ' "`. Url phải bắt đầu bằng chữ/số, không
chứa khoảng trắng/ký tự điều khiển, dài tối đa 2048. Có scheme thì chỉ `http://` hoặc `https://`; không `//` thì dấu `:`
chỉ hợp lệ khi là `host:port` (host có dấu chấm, cổng 1..5 chữ số). `//host` (protocol-relative), `mailto:`, `tel:`,
`javascript:` đều là `LINK_INVALID`; host trần (`github.com/x`) được chấp nhận và chuẩn hóa lúc publish.
Engine remote chung hằng `MappingVersions.REMOTE_ENGINES` cho allowlist claim và loại trừ khỏi reaper nội bộ.

Span là `{page, start, end, text}`, offset theo code point, `text` bằng đúng đoạn raw text.

## Lỗi và issue

Lỗi cấu trúc (sai kiểu/khóa, mảng > 300) trả 422 `INVALID_RESULT` cho cả kết quả, kể cả mục bị tắt/cắt.
Lỗi giá trị bỏ mục/trường kèm issue (field `objective|hometown|references|achievements|salary|links`):
`TEMPLATE_EVIDENCE_INVALID`, `TEMPLATE_VALUE_INVALID`, `TEMPLATE_TRUNCATED` (vượt maxItems, cắt đuôi),
`LINK_INVALID`, `CONTACT_IN_REFERENCE`, `FIELD_DISABLED` (mục tắt có dữ liệu). Các mã này do server sở hữu;
worker báo chúng trong `issues` bị 422.

**Span reference hợp lệ** (dùng để loại liên hệ, độc lập với việc mục có được giữ hay không):
`references[].span` đúng offset; dài tối đa 1500 code point; không giao với evidence `fullName` ứng viên đã chấp nhận;
evidence `name` của mục (nếu đúng offset) nằm trong span, hoặc nếu `name` null/sai offset thì ít nhất một evidence
`title`/`company` đúng offset nằm trong span. Span không hợp lệ ⇒ mục bị bỏ kèm `TEMPLATE_EVIDENCE_INVALID`
và span đó không được dùng để loại liên hệ. Span của mọi mục hợp lệ cấu trúc đều được dùng, kể cả mục bị bỏ vì lỗi giá trị
khác, bị cắt `maxItems` hoặc khi `references` bị tắt.

Siết liên hệ: email/phone (primary và `other`) có evidence nằm trong `span` của một reference bị bỏ khỏi
liên hệ ứng viên kèm `CONTACT_IN_REFERENCE` (field `references`), áp sau `verifyCore`.
Engine 3.0 không nhận `other:url`: có thì bỏ và ghi `LINK_INVALID` (field `links`), không 422.

## Envelope schema 5

`TemplateMappingResult` = envelope 4 + `template` (giá trị nguyên văn + evidence; link ANNOTATION lưu
`{extractionId, page, index, text}`). RELATION_CODE, lương chuẩn hóa, KIND link, tỉnh tính lúc publish.
Envelope 1–4 và digest không đổi. `CompletedMappings` đọc schema 5; `PublicationService` xử lý lõi/extended
như envelope 4 và chưa publish template.
