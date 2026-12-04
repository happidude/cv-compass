# API tìm kiếm ứng viên D4a

Các endpoint yêu cầu đăng nhập USER hoặc ADMIN. `GET /api/candidates` và
`GET /api/candidates/{id}` giữ nguyên.

`GET /api/candidates/search` nhận `q`, `company` (luôn là tên), `companyId` (id), `title` (id hoặc tên),
`function`, `seniority`, `scope`, `industry`, `province`, `minYears`, `maxYears`,
`cursor`, `limit`. Các nhóm mã và tỉnh có thể lặp tham số; OR trong nhóm và AND
giữa các nhóm. Mã phải ACTIVE, đúng KIND. Tỉnh dùng tên chuẩn, ví dụ `Hà Nội`.
Số năm lọc là `floor(totalExperienceMonths / 12)`, bao gồm hai đầu. Khi có
`minYears` hoặc `maxYears`, hồ sơ chưa có số tháng (`null`) bị loại khỏi kết quả.

`company` luôn là tên dạng text, kể cả chuỗi toàn chữ số như `1080` hoặc `24`.
`companyId` nhận đúng một số nguyên dương kiểu long (tối đa `9223372036854775807`).
Chỉ gửi một trong `company` và `companyId`; gửi cả hai, kể cả `company` trống,
trả 400 với field `companyId`. Khi chọn công ty từ gợi ý danh mục, UI gửi
`companyId`; khi gõ tên tự do, UI gửi `company`.

Tên và từ khóa được fold bằng quy tắc catalog. Từ khóa khớp toàn văn hoặc word
trigram; tên công ty/chức danh ưu tiên toàn bộ entry khớp chính xác tên đã fold
hoặc alias DONE. Chỉ khi không có khớp chính xác mới dùng trigram, lấy tối đa
`resolve-limit` entry theo similarity giảm dần. Ngoài đối chiếu catalog, bộ lọc
có thể khớp chuỗi trong văn bản index khi chưa liên kết catalog. Công ty còn khớp
qua công ty con có parent tương ứng. `companyId` chỉ khớp `COMPANY_IDS` hoặc
`PARENT_COMPANY_IDS`, không tìm chuỗi id trong văn bản; id không tồn tại trả kết
quả rỗng. `company` toàn số vẫn dùng cùng quy tắc tên: NAME_FOLDED/alias DONE,
fallback trigram với `resolve-limit`, và LIKE trong `SEARCH_TEXT`. `title` giữ
hành vi id hoặc tên hiện có; title dạng id chỉ khớp catalog. Các ký tự `%`, `_`, `\`
trong bộ lọc văn bản là ký tự thường, không phải wildcard. Tham số sai trả 400 `ApiError`, với
`details[].field` chỉ tham số; lỗi mã taxonomy ưu tiên FUNCTION, SENIORITY, SCOPE,
INDUSTRY theo thứ tự cố định.

| Đầu vào sai | HTTP / code | `details[].field` |
| --- | --- | --- |
| `companyId=abc`, trống, số thập phân, ≤ 0 hoặc tràn long | 400 / `VALIDATION_ERROR` | `companyId` |
| `companyId` lặp (kể cả cùng giá trị) | 400 / `VALIDATION_ERROR` | `companyId` |
| Có cả `company` và `companyId` | 400 / `VALIDATION_ERROR`; thông điệp yêu cầu chỉ dùng một trong hai | `companyId` |

Ví dụ (sau khi đăng nhập):

```text
GET /api/candidates/search?company=1080
GET /api/candidates/search?company=24&limit=20
GET /api/candidates/search?companyId=22&title=Manager
```

Hai ví dụ đầu tìm tên và văn bản; ví dụ cuối lọc công ty id 22 trực tiếp hoặc
qua tập đoàn mẹ. `company=22&companyId=22` và `companyId=22&companyId=22` đều trả 400.

Response là `{content: [...], nextCursor: string|null, hasNext: boolean}`. Mỗi mục:

```json
{
  "id": 123,
  "fullName": "Hồ sơ minh họa",
  "currentTitle": {"id": 11, "name": "Chức danh minh họa", "aiNormalized": true},
  "currentCompany": {"id": 22, "name": "Công ty minh họa", "parentName": null, "aiNormalized": false},
  "province": "Hà Nội",
  "totalExperienceMonths": 35,
  "experienceEstimated": true,
  "score": 1090.000000,
  "matchReasons": ["COMPANY_DIRECT", "COMPANY_CURRENT", "TITLE_CATALOG", "TITLE_CURRENT"],
  "matchedCompany": {"id": 22, "name": "Công ty minh họa"}
}
```

`currentTitle`, `currentCompany`, `matchedCompany`, tỉnh và số tháng có thể null.
`aiNormalized` là `ORIGIN=AI`. `matchedCompany` ưu tiên công ty khớp trực tiếp,
sau đó tập đoàn mẹ; khớp văn bản đơn thuần không có entry thì null.
Tổng kinh nghiệm là số **DỰ TÍNH**, đồng bộ với `ExperienceTotals`;
`experienceEstimated` luôn true. API không trả hoặc lọc giới tính, ngày sinh, tuổi,
email hoặc điện thoại.

`matchReasons` giữ thứ tự: `COMPANY_DIRECT` (liên kết trực tiếp), `COMPANY_PARENT`
(qua tập đoàn mẹ), `COMPANY_TEXT` (tên trong văn bản), `COMPANY_CURRENT` (công ty
hiện tại hoặc parent khớp), `TITLE_CATALOG` (chức danh liên kết), `TITLE_TEXT`
(chức danh trong văn bản), `TITLE_CURRENT` (chức danh hiện tại), `KEYWORD_TEXT`
(`ts_rank > 0`), `KEYWORD_FUZZY` (word trigram).

`companyId` giữ các lý do `COMPANY_DIRECT`, `COMPANY_PARENT`, `COMPANY_CURRENT`
và thưởng tương ứng; không sinh `COMPANY_TEXT`. `company` giữ ngữ nghĩa xếp hạng
theo tên, kể cả tên toàn số.

Cấu hình dưới `cv.search.query`:

| Property | Mặc định |
| --- | --- |
| `default-limit` | 20 |
| `max-limit` | 50 (không vượt 50) |
| `suggest-limit` | 10 (không vượt 50) |
| `resolve-limit` | 5 (không vượt 50, chỉ giới hạn fallback trigram) |
| `trigram-threshold` | 0.3 (resolve entry và gợi ý, lớn hơn 0, tối đa 1) |
| `keyword-trigram-threshold` | 0.5 (word trigram của `q`, lớn hơn 0, tối đa 1) |
| `weights.company-direct` | 1000 |
| `weights.company-parent` | 600 |
| `weights.title-catalog` | 200 |
| `weights.title-catalog-bonus` | 30 (thưởng chức danh catalog trong bậc công ty) |
| `weights.company-current` | 40 |
| `weights.title-current` | 20 |
| `weights.company-text`, `weights.title-text` | 10 mỗi loại |
| `weights.keyword-text`, `weights.keyword-fuzzy` | 10 mỗi loại |

Điểm nền chọn bậc cao nhất: trực tiếp > tập đoàn mẹ > chức danh catalog > văn bản.
Cộng các thưởng văn bản/hiện tại; trong bậc công ty trực tiếp hoặc tập đoàn mẹ,
khớp chức danh catalog còn cộng `title-catalog-bonus`. Bậc nền chức danh không
cộng lại thưởng này. Điểm toàn văn dùng `ts_rank(...,32)` giới hạn
trong [0,1], nhân trọng số; fuzzy cộng trọng số khi khớp. Cấu hình khởi động bị từ
chối nếu bậc dưới cộng mọi thưởng có thể vượt bậc trên, kể cả làm tròn 6 chữ số.

Kết quả sắp `score DESC, id DESC`. Dùng nguyên `nextCursor` cho trang tiếp theo
và giữ các bộ lọc; cursor mờ base64url chứa score 6 chữ số và id. `hasNext=false`
thì `nextCursor=null`. Phân trang không tạo snapshot: cập nhật index hoặc đổi
trọng số giữa các request có thể thay đổi kết quả.

`GET /api/candidates/search/options` trả `{FUNCTION:[{code,label}], SENIORITY:...,
SCOPE:..., INDUSTRY:..., provinces:[...]}`: chỉ mã ACTIVE, nhãn tiếng Việt, tỉnh
distinct đang có trong index sắp theo tên bằng collation DB.

`GET /api/candidates/search/companies?q=...` trả tối đa `suggest-limit` mục
`{id,name,parentName}` theo prefix hoặc trigram của tên/alias DONE đã fold.
Từ khóa trống trả mảng rỗng. Chuỗi một ký tự vẫn dùng prefix/trigram theo ngưỡng,
giữ giới hạn và thứ tự xác định (tên chính xác trước, similarity giảm dần, tên rồi
id giảm dần khi bằng điểm). Chưa đăng nhập trả 401 cho cả ba endpoint.

Test hiệu năng tạo ít nhất 10.000 hồ sơ tổng hợp, ANALYZE rồi EXPLAIN chính SQL
API cho từ khóa chọn lọc 1%, mảng công ty (`companyId`, case `arrays`) và tên công ty.
Các case phải dùng index
SEARCH_TSV/SEARCH_TEXT, COMPANY_IDS/PARENT_COMPANY_IDS và SEARCH_TEXT tương ứng;
index FUNCTION_CODES không đủ để chứng minh case công ty. Nếu planner chọn scan, test dùng
`SET LOCAL enable_seqscan=off` để chứng minh GIN dùng được. Kết quả đo in
`SEARCH_PERF ...`, không đặt ngưỡng thời gian cố định.

## Search v2 — vị trí làm việc

Hai endpoint `POST /api/candidates/search/v2` và
`POST /api/candidates/search/v2/suggest` yêu cầu session USER/ADMIN và CSRF như các
POST hiện có. Cờ `cv.search.v2.enabled` mặc định false; tắt cờ trả **404**.
Trước khi bật, chạy rebuild chỉ mục theo quy trình hiện có.
Chi tiết bật/tắt, làm mới gợi ý, quay lại D4a và script đo:
[Runbook Search v2](search-v2-runbook.md).

### Request tìm kiếm

Ví dụ dưới đây hoàn toàn là dữ liệu tự bịa; ID phải lấy từ danh mục/gợi ý thực tế:

```json
{
  "position": {
    "titles": {"ids": [11], "equivalent": true},
    "companies": {"ids": [22], "includeGroup": true},
    "products": {"text": ["Mì minh họa"], "domains": ["FMCG"]},
    "freeText": []
  },
  "filters": {
    "provinces": ["01"],
    "birthYear": {"from": 1980, "to": 2000},
    "gender": "MALE",
    "languages": ["en"]
  },
  "limit": 30,
  "cursor": null
}
```

Các mảng bỏ qua tương đương mảng rỗng; `equivalent` và `includeGroup` mặc định true.
Phải nhập ít nhất một tiêu chí hoặc bộ lọc. OR trong loại, AND giữa các loại trên
cùng nhóm vị trí; mỗi phần tử `freeText` đều phải khớp. Sản phẩm và domain là hai
tiêu chí riêng. Chức danh/công ty dùng ID nguyên dương đúng loại. Domain phải là
mã ACTIVE khác OTHER; tỉnh là **mã tỉnh hiệu lực**, không phải tên. Giới tính chỉ
nhận MALE/FEMALE; ngôn ngữ là mã hai chữ thường (tối đa 10 mã, yêu cầu có tất cả).
Năm sinh nhận một hoặc hai cận, bao gồm hai đầu, từ 1900 đến năm hiện tại.
Chip chữ được trim, dài 1–100 ký tự; tổng chip mặc định tối đa 10.
`limit` mặc định 30, tối đa 50 (theo `cv.search.v2.*`).

### Response tìm kiếm

```json
{
  "content": [{
    "id": 123,
    "fullName": "Hồ sơ tổng hợp minh họa",
    "group": "UNKNOWN",
    "score": 0.750000,
    "bestExperience": {
      "id": "00000000-0000-0000-0000-000000000001",
      "companyId": 22,
      "companyRaw": "Công ty ví dụ",
      "companyName": "Công ty ví dụ",
      "parentCompanyName": null,
      "titleId": 11,
      "titleRaw": "Quản lý ví dụ",
      "titleName": "Quản lý ví dụ",
      "startDate": "2020-01-01",
      "endDate": "2024-01-01"
    },
    "matches": [
      {"criterion": "TITLE", "kind": "EXACT", "score": 1,
       "value": 11, "evidence": {"experienceId": "00000000-0000-0000-0000-000000000001", "productId": null, "field": "TITLE", "documentId": null}},
      {"criterion": "COMPANY", "kind": "DIRECT", "score": 1,
       "value": 22, "evidence": {"experienceId": "00000000-0000-0000-0000-000000000001", "productId": null, "field": "COMPANY", "documentId": null}},
      {"criterion": "DOMAIN", "kind": "INDUSTRY", "score": 1,
       "value": "FMCG", "evidence": {"experienceId": "00000000-0000-0000-0000-000000000001", "productId": null, "field": "COMPANY_INDUSTRY", "documentId": null}}
    ],
    "unknown": ["PRODUCT", "BIRTH_YEAR"],
    "province": {"code": "01", "name": "Hà Nội", "source": "CURRENT_ADDRESS"},
    "aiSuggested": false
  }],
  "nextCursor": null,
  "hasNext": false
}
```

`bestExperience` có thể null khi chỉ lọc và ứng viên không có kinh nghiệm. Tên
`companyName`, `parentCompanyName`, `titleName` đọc từ catalog; ngày và các trường
không có dữ liệu trả null. Tỉnh đọc từ địa chỉ hiện tại trong chỉ mục, không suy ra
từ vị trí làm việc; không biết tỉnh thì `province=null`.

`matches` chỉ chứa tiêu chí vị trí đã nhập và có MATCH: TITLE, COMPANY, PRODUCT,
DOMAIN, FREE_TEXT. Một lý do cho mỗi loại OR; mỗi chip freeText có lý do riêng.
Kiểu khớp: TITLE EXACT/ALIAS/EQUIVALENT; COMPANY DIRECT/ALIAS/GROUP; PRODUCT và FREE_TEXT
EXACT/FUZZY; DOMAIN EXACT (sản phẩm)/INDUSTRY (ngành công ty). Với chức danh đã liên kết,
ALIAS là tên gốc khớp bí danh DONE của đúng chức danh. Khi TITLE_ID hoặc COMPANY_ID
chưa liên kết (NULL), chữ đã fold trong EXPERIENCE_INDEX phải bằng tên chuẩn hoặc
bí danh DONE đúng KIND của mục HR chọn: khớp này là ALIAS, điểm 1, hạng như EXACT.
Không suy chức danh tương đương từ bí danh của một mục khác. Khi includeGroup=true,
tên/bí danh DONE của công ty con trực tiếp cũng khớp GROUP với groupScore (mặc định 0,7).
Không suy ngành công ty cho domain từ dòng chưa có COMPANY_ID. Dòng đã có ID dùng ID,
không lấy chữ để thay một liên kết khác. Vẫn phải khớp trên cùng một vị trí; chữ khác
không được bù bằng gần đúng. Seed dùng `=` trên chỉ mục chữ, với mảng tên/bí danh tra
trước bằng CTE có tham số. Evidence ALIAS dùng field TITLE/COMPANY và tham chiếu đúng dòng.
`value` luôn là ID, mã hoặc chữ HR
nhập, không phải văn bản CV. Evidence chỉ có tham chiếu experienceId, productId,
field (TITLE, COMPANY, PRODUCT_NAME, PRODUCT_DOMAIN, COMPANY_INDUSTRY), documentId
của đúng dòng nguồn nếu có. Không trả đoạn trích; ngoài titleRaw/companyRaw của
bestExperience, không trả văn bản nội dung CV. Mở bằng chứng qua API chi tiết có
kiểm tra quyền hiện có.

Thứ tự nhóm: EXACT → EQUIVALENT → UNKNOWN. EQUIVALENT chỉ khi cùng cặp nhóm nghề
và cấp bậc catalog, bỏ OTHER. UNKNOWN khi và chỉ khi `unknown` không rỗng; trong
UNKNOWN vẫn ưu tiên chức danh đúng trước tương đương. `unknown` chỉ liệt kê tiêu
chí đã yêu cầu bị thiếu, theo thứ tự PRODUCT, DOMAIN, PROVINCE, BIRTH_YEAR, GENDER,
LANGUAGES. Biết khác giá trị thì loại; có sản phẩm nhưng không khớp domain (kể cả
domain null) thì loại nếu ngành công ty cũng không khớp. Không có sản phẩm xét
theo cả nhóm vị trí. Truy vấn chỉ sản phẩm/domain không kéo mọi hồ sơ thiếu sản
phẩm vào UNKNOWN: phải có neo chức danh/công ty/chữ tự do khớp thật.

Điểm là trung bình các tiêu chí vị trí đã nhập (mỗi loại trọng số bằng nhau;
mỗi chip freeText tính riêng): TITLE 1; COMPANY DIRECT/ALIAS 1, GROUP mặc định 0,7;
PRODUCT/FREE_TEXT dùng word trigram cao nhất đạt ngưỡng mặc định 0,5; DOMAIN 1.
UNKNOWN tính 0; bộ lọc không cộng điểm; chỉ lọc thì điểm 0. Domain có thể dùng
ngành công ty chỉ với FMCG, FOOD_BEVERAGE, LOGISTICS, AGRICULTURE, MANUFACTURING,
CONSTRUCTION_REAL_ESTATE. Ứng viên lấy nhóm vị trí tốt nhất, không cộng các nhóm.
`aiSuggested=true` khi bestExperience có liên kết chức danh/công ty và
NORMALIZATION_ORIGIN=AI và STATE=UNVERIFIED; dòng đã được người duyệt, USER hoặc
không có tín hiệu AI thì false.

Kết quả sắp theo hạng 1–4 (EXACT, EQUIVALENT, UNKNOWN đúng, UNKNOWN tương đương),
điểm giảm dần, ID ứng viên giảm dần. Gửi nguyên `nextCursor` làm `cursor` cho
trang sau và giữ position/filters. Cursor opaque base64url có dấu vân tay truy
vấn, không ký; đổi tiêu chí dùng cursor cũ trả **400**, không gây 500. Có thể đổi
limit. `hasNext=false` thì `nextCursor=null`. Đây là keyset, không phải snapshot;
thay đổi dữ liệu/chỉ mục/cấu hình giữa các trang có thể đổi kết quả.

### Gợi ý (S2)

`POST /api/candidates/search/v2/suggest` nhận:

```json
{"text": "minh", "kinds": ["TITLE", "COMPANY", "PRODUCT", "DOMAIN"]}
```

`text` tối đa 100 ký tự; ít hơn 2 ký tự sau fold trả `[]` (ngưỡng cấu hình).
`kinds` bỏ qua/rỗng chọn cả bốn loại. Prefix trước, trigram bổ sung; mặc định tối
đa 8 mục. Ví dụ dữ liệu tự bịa:

```json
[
  {"kind": "TITLE", "id": 11, "code": null, "label": "Quản lý minh họa", "parentName": null, "candidateCount": 3},
  {"kind": "DOMAIN", "id": null, "code": "FMCG", "label": "Hàng tiêu dùng", "parentName": null, "candidateCount": 5}
]
```

TITLE/COMPANY có id catalog; DOMAIN có code; PRODUCT dùng label làm chip chữ.
Số ứng viên là số tính sẵn khi refresh gợi ý, có thể chậm hơn dữ liệu nguồn.

### Phân tích câu (S4)

`POST /api/candidates/search/v2/parse` nhận `{"text":"Giám đốc Kinh doanh - Masan - Omachi"}`.
Trim trước khi kiểm tra độ dài 1–300 ký tự Unicode (cấu hình
`cv.search.v2.parse-max-length`). Không tự chạy tìm kiếm.

```json
{
  "chips": [
    {"type":"TITLE","kind":"TITLE","id":11,"label":"Giám đốc Kinh doanh"},
    {"type":"COMPANY","kind":"COMPANY","id":22,"label":"Masan"},
    {"type":"PRODUCT","kind":"PRODUCT","label":"Omachi"}
  ],
  "truncated": false
}
```

Ví dụ dùng danh mục tự bịa. Backend tách đoạn theo `,`, `|` và chỉ tách theo `-`
khi có khoảng trắng ít nhất một bên (` - `, ` -`, `- `); giữ nguyên `Coca-Cola`,
`Bà Rịa-Vũng Tàu`. Mỗi cụm có hai dạng tra cứu: fold token nguyên vẹn và fold
sau khi cắt chỉ các dấu `.,;:()[]"'!?…` ở đầu/cuối mỗi token; nếu cắt hết token
thì giữ dạng nguyên vẹn. Ưu tiên dạng nguyên vẹn khi cả hai dạng cùng khớp,
giữ vị trí token trong chuỗi gốc. Một SQL tra tất cả dạng của các cụm liên tiếp
tối đa sáu từ bằng `TEXT_FOLDED =`, giữ mọi token kể cả dạng fold trùng từ nối;
chọn cụm dài nhất trước và loại phần chồng lấn, trả chip theo thứ tự xuất hiện.
Sau khi chọn cụm, chỉ bỏ token có dạng fold `tai`, `o`, `tung`, `lam`, `at`, `in`
nếu token đó không thuộc cụm đã khớp. Token `tai`/`o` bị bỏ ưu tiên COMPANY
cho cụm khớp hoặc khoảng chưa khớp ngay sau nó (nếu có lựa chọn COMPANY).

Cùng cụm khớp nhiều loại/ID trả `{"type":"AMBIGUOUS","text":"…","options":[…]}`;
mỗi lựa chọn có `kind`, `id` hoặc `code` nếu có, và `label`. Khoảng chưa khớp
trả `{"type":"SUGGEST","text":"massan","candidates":[…]}` khi similarity đạt
`suggest-similarity`; không đủ ngưỡng trả `{"type":"FREE_TEXT","text":"…"}`.
Khoảng chưa khớp bị cắt tại mỗi token nối bị bỏ, không ghép qua token đó;
text chip giữ đúng chuỗi gốc của khoảng, gồm dấu câu và khoảng trắng bên trong.
Đầu vào similarity cắt cùng tập dấu ở đầu/cuối khoảng trước khi fold;
nếu cắt hết thì giữ nguyên, text chip vẫn giữ chuỗi gốc.
Ngưỡng trigram chỉ được đặt một lần trong transaction parse khi cần gợi ý.

Tối đa `max-chips` chip; bỏ phần sau và báo `truncated=true` khi còn nội dung.
`parse-max-phrases` mặc định 1000, miền 1–2000; vượt giới hạn sinh cụm trả 400
field `text` trước khi truy vấn. `parse-max-length` có miền cấu hình 1–300.
Biến môi trường tương ứng: `CV_SEARCH_V2_PARSE_MAX_LENGTH`,
`CV_SEARCH_V2_PARSE_MAX_PHRASES`.

### Tìm chính xác theo thông tin cá nhân (S4)

`POST /api/candidates/search/v2/person` nhận body JSON, ví dụ dữ liệu tự bịa:

```json
{"text":"0909.123.456","mode":"PHONE"}
```

`text` được trim, dài 1–100 ký tự Unicode; giới hạn cấu hình
`cv.search.v2.person-max-length` (miền 1–100), biến môi trường
`CV_SEARCH_V2_PERSON_MAX_LENGTH`. `mode` tùy chọn, nhận EMAIL, PHONE hoặc NAME.
Nếu bỏ qua/null: có `@` chọn EMAIL; sau khi bỏ khoảng trắng, dấu chấm, gạch,
ngoặc và tiền tố `+84`, chuỗi có 9–15 chữ số chọn PHONE; còn lại chọn NAME.
Chế độ được chỉ định luôn ưu tiên hơn nhận dạng tự động. PHONE ép chế độ nhưng
giá trị không hợp lệ trả 400 field `text`.

Email chuẩn hóa bằng `PersonFields.email`; điện thoại bằng `PersonFields.phone`;
tên dùng `CatalogText.fold`. `0909.123.456` và `+84 909 123 456` cùng tra giá trị
`0909123456`. Tên có dấu/không dấu, email hoa/thường khớp cùng giá trị chuẩn hóa.
Truy vấn dùng `=` trên NAME_FOLDED/EMAIL_NORMALIZED/PHONE_NORMALIZED tương ứng
của `SEARCH.CANDIDATE_INDEX`, không khớp tiền tố hoặc xếp hạng.

```json
{
  "mode":"PHONE",
  "content":[{"id":123,"fullName":"Hồ sơ tổng hợp minh họa","bestTitle":null,"bestCompany":null}]
}
```

Tên hiển thị lấy `PROFILES.FULL_NAME` như D4a/S3. `bestTitle`/`bestCompany` lấy
tên catalog qua CURRENT_TITLE_ID/CURRENT_COMPANY_ID của hồ sơ; không có thì null.
Kết quả sắp theo candidateId giảm dần, tối đa `cv.search.v2.max-limit` (mặc định
50); không có phân trang hoặc điểm. Không gộp các hồ sơ trùng tên/email/SĐT.
Không có kết quả trả `content:[]`. Không đưa giá trị cá nhân vào log.

### Danh mục bộ lọc (S4)

`GET /api/candidates/search/v2/options` trả:

```json
{
  "provinces":[{"code":"79","name":"Thành phố Hồ Chí Minh"}],
  "provinceAliases":[{"alias":"Bình Dương","code":"79"},{"alias":"TPHCM","code":"79"}],
  "languages":[{"code":"en","label":"en"}],
  "domains":[{"code":"FMCG","label":"Hàng tiêu dùng nhanh"}]
}
```

Ví dụ rút gọn; danh sách tỉnh đầy đủ có 34 tỉnh ACTIVE, sắp theo tên bằng
collation tiếng Việt. Bí danh lấy NAME/OLD_NAME/ALIAS của tỉnh ACTIVE; UI fold
`alias` khi tìm tên cũ hoặc `tphcm`. Domain lấy TAXONOMY DOMAIN ACTIVE, bỏ OTHER.

Khảo sát nguồn catalog và tài nguyên danh mục hiện có không thấy danh mục
ngôn ngữ dùng chung. Vì vậy languages lấy mã distinct không null từ
`SEARCH.CANDIDATE_INDEX.LANGUAGE_CODES`, sắp theo mã; label dùng chính mã nguồn,
không tự tạo bản dịch hoặc thêm ngôn ngữ chưa có trong dữ liệu. Danh sách có thể
rỗng khi chỉ mục chưa có mã ngôn ngữ.

Các endpoint S4 yêu cầu session/quyền và CSRF cho POST như endpoint v2 hiện có;
cờ `cv.search.v2.enabled=false` thì endpoint không đăng ký (404 khi đã xác thực).

### Lỗi v2

| Trường hợp | HTTP / nội dung |
| --- | --- |
| Sai kiểu, field lạ, thiếu mọi điều kiện, ID sai/không tồn tại/khác loại, mã không hợp lệ, giới hạn sai | 400 `VALIDATION_ERROR`, `details[].field` chỉ đường dẫn như `position.titles.ids[0]`, `filters.birthYear` hoặc `limit` |
| Cursor sai định dạng, vượt miền hoặc thuộc truy vấn khác | 400 `VALIDATION_ERROR`, field `cursor` |
| Gợi ý thiếu/sai text, text quá dài, kinds sai | 400 `VALIDATION_ERROR`, field `text` hoặc `kinds` |
| Parse thiếu/sai text, text rỗng/quá dài, vượt số cụm sinh ra | 400 `VALIDATION_ERROR`, field `text` |
| Person thiếu/sai text, text rỗng/quá dài, PHONE không hợp lệ | 400 `VALIDATION_ERROR`, field `text` |
| Person mode sai kiểu hoặc ngoài EMAIL/PHONE/NAME | 400 `VALIDATION_ERROR`, field `mode` |
| Cờ v2 tắt | 404 |

Không đưa câu tìm kiếm hoặc các bộ lọc cá nhân vào URL/log.
