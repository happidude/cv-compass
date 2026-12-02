# CV Compass — Thiết kế Search Engine (Search v2)

02/12/2026 · Thiết kế đã thống nhất với chủ dự án, **chưa có code**. Phân tích và lý do chọn: `search-v2-analysis.md`. Bản online (Docs): https://claude.ai/artifact/WXMExeDMsXEpTjH56cfizn

## 1. Mục tiêu và phạm vi

HR tìm đúng ứng viên theo 3 mẫu của khách hàng (chức danh – sản phẩm – công ty – khu vực, thêm năm sinh, giới tính, ngôn ngữ), với top 20–30 xếp đúng và mỗi kết quả có lý do kèm đoạn trích từ CV.

**Trạng thái:** đã đối chiếu source `develop` @594952b (02/12): phase V3 đã merge slice A, B, C, D0, D1 (bảng V18, hợp đồng extended, worker gửi v3, chính sách publish theo nguồn, gộp kinh nghiệm khi đọc); D2, D3 (ghi dữ liệu vào 5 bảng mới), E (API/UI) và F (OCR lại) chưa merge.

| Trong phạm vi | Ngoài phạm vi (sau) |
| --- | --- |
| Chức danh, công ty (+ tập đoàn mẹ), sản phẩm/domain — khớp cùng một vị trí | Số năm kinh nghiệm, "đang làm", độ gần đây |
| Bộ lọc tỉnh (34 tỉnh mới), khoảng năm sinh, giới tính, ngôn ngữ | Kỹ năng, học vấn, chứng chỉ |
| Autocomplete + phân tích câu gõ thành chip | Dán JD, AI hiểu câu, AI xếp lại top 30 |
| Tìm theo tên/SĐT/email (khớp chính xác) | Phân loại sản phẩm, danh mục sản phẩm |
| Nhóm tương đương, nhóm "Chưa rõ", lý do + evidence | Phân quyền chi tiết, embedding trên VPS |
| Bộ câu hỏi chuẩn + đo mốc D4a | Tiêu chí loại trừ (không cần) |

## 2. Kiến trúc tổng quan

Lõi tìm kiếm là tất định: chip có ID → SQL khớp chức danh, công ty, sản phẩm trên cùng một dòng vị trí → lọc cấp ứng viên → xếp nhóm. AI không nằm trong luồng này ở phase search.

![Luồng tìm kiếm · 7 bước, 4 nguồn dữ liệu](search-v2-flow.png)

1. HR nhập: gõ + chọn gợi ý (nguồn `SEARCH.SUGGESTIONS`), chọn bộ lọc.
2. Chip → Query DSL: JSON có ID, backend kiểm tra.
3. Khớp cùng vị trí (SQL) trên `CANDIDATE.EXPERIENCES` + `CANDIDATE.EXPERIENCE_PRODUCTS`.
4. Lọc cấp ứng viên trên `SEARCH.CANDIDATE_INDEX` (+ `CATALOG.PROVINCES` 63 → 34).
5. Gom theo nhóm vị trí và theo ứng viên: giữ vị trí tốt nhất, không cộng điểm.
6. Phân nhóm + điểm: Khớp đúng → Tương đương → Chưa rõ.
7. Top 30 + lý do: kiểu khớp, tham chiếu evidence (đoạn trích theo vị trí ký tự).

Các bước 3–6 chạy trong một truy vấn PostgreSQL; bước 1 gọi API gợi ý riêng, nhanh hơn và không chạy tìm.

## 3. Mô hình dữ liệu tìm kiếm

Khớp vị trí dùng thẳng bảng gốc `CANDIDATE.EXPERIENCES` (mỗi dòng là một vị trí trong một tài liệu) và `CANDIDATE.EXPERIENCE_PRODUCTS`; chỉ dựng bảng chỉ mục riêng nếu đo ở S0 cho thấy chậm. Lý do: ít bảng phải đồng bộ, ~500k dòng với index phù hợp thường đủ nhanh. Bảng dưới đã đối chiếu với @594952b.

| Bảng / thành phần | Trạng thái @594952b | Dùng cho search |
| --- | --- | --- |
| `CANDIDATE.EXPERIENCES` | Đã có. `ID` là uuid; `COMPANY_ID`, `TITLE_ID` trỏ danh mục; `FUNCTION_CODES` (jsonb, ≤ 2 mã), `SENIORITY_CODE`, `INDUSTRY_CODES`, `SCOPE_CODE` nằm ngay trên dòng | Khớp chức danh + công ty cùng dòng; nhóm tương đương dùng mã nhóm nghề + cấp bậc của dòng |
| `CATALOG.ENTRIES` / `ALIASES` | Đã có: `PARENT_ID`; chức danh có `FUNCTION_CODES` (text[]), `SENIORITY_CODE`; công ty có `INDUSTRY_CODE` | Nguồn autocomplete + tra ID; tập đoàn mẹ; lấy mã nhóm nghề/cấp bậc của chức danh HR chọn |
| `CANDIDATE.EXPERIENCE_PRODUCTS` | Bảng đã có (V18), **chưa ghi dữ liệu** (chờ V3 D2/D3) | `EXPERIENCE_ID` (uuid), `NAME_FOLDED` (trigram), `CLIENT_FOLDED`, `DOMAIN_CODE` (27 mã domain-v0) hoặc `OTHER` + `DOMAIN_OTHER_LABEL`; duy nhất theo (vị trí, tên) |
| `CANDIDATE.LANGUAGES` | Bảng đã có (V18), chưa ghi dữ liệu | `LANGUAGE_CODE` (2 chữ ISO, null khi không nhận ra), `LANGUAGE_KEY` |
| `CANDIDATE.PROFILES` | Đã có | `LOCATION_PROVINCE` (tên tỉnh theo 63 tỉnh cũ); giới tính và ngày sinh nằm trong `BASIC` (jsonb) |
| `CATALOG.PROVINCES` (mới) | Đề xuất | Quy đổi tỉnh cũ (63) → tỉnh mới (34), tên đã fold, bí danh ("tphcm", "hcm", "sai gon") |
| Địa điểm theo vị trí | Chưa trích | Cột tỉnh trên EXPERIENCES khi bổ sung trích xuất |
| `SEARCH.CANDIDATE_INDEX` | Đã có; từ D1 đọc kinh nghiệm đại diện (`representativeExperiences`) nên không cộng trùng | Thêm: tỉnh mới hiệu lực, năm sinh, giới tính, mảng mã ngôn ngữ cho bộ lọc cấp ứng viên |
| `SEARCH.SUGGESTIONS` (mới) | Đề xuất | Gợi ý tính sẵn: loại, ID hoặc chữ, nhãn, chữ đã fold, số ứng viên |

**Một ứng viên nhiều CV:** cùng một vị trí có thể xuất hiện ở nhiều tài liệu. Từ D1, `ExperienceGroups` gộp khi đọc các dòng cùng công ty + chức danh chuẩn hóa và có kỳ chồng lấn thành một nhóm, với một dòng đại diện (dòng HR trước, rồi tài liệu mới nhất). Search khớp theo từng dòng (sản phẩm gắn với dòng của chính tài liệu đó), rồi gom các dòng khớp về nhóm để không đếm và không hiển thị trùng. Phải dùng lại đúng hàm gộp này, không viết luật gộp thứ hai trong module search.

**Index:** B-tree cho ID/khóa ngoại (EXPERIENCES.TITLE_ID, COMPANY_ID, CANDIDATE_ID); GIN trigram cho tên sản phẩm và cột chữ của bảng gợi ý; B-tree `text_pattern_ops` cho khớp đầu chữ; GIN cho mảng mã trong CANDIDATE_INDEX.

**Giá trị suy ra (tất định, không dùng AI):** năm sinh = năm của `dateOfBirth` trong `PROFILES.BASIC`; giới tính = giá trị `gender` CV ghi; tỉnh mới = tra bảng quy đổi từ `LOCATION_PROVINCE` (hoặc tên tỉnh mới trong địa chỉ). Chuỗi fold bằng `com.cvcompass.backend.text.Fold`. Không có dữ liệu → null (Chưa rõ).

## 4. Ô tìm kiếm: autocomplete và phân tích câu

Đường chính là gõ từng phần rồi chọn gợi ý: mỗi lần chọn tạo một chip có ID, nên không phải đoán ý HR. Gõ cả câu rồi Enter là đường dự phòng.

**Autocomplete**

1. HR ngừng gõ ~200 ms và đoạn đang gõ ≥ 2 ký tự → frontend gọi API gợi ý.
2. Backend fold đoạn đó bằng `Fold` (NFC, bỏ dấu, chữ thường, gộp khoảng trắng).
3. Tìm trong `SEARCH.SUGGESTIONS`: khớp đầu chữ (`LIKE 'masa%'`, có index) trước; thiếu thì bổ sung khớp gần đúng trigram để đỡ gõ sai.
4. Trả tối đa ~8 gợi ý, mỗi gợi ý có nhãn loại (chức danh / công ty / sản phẩm / domain) và số ứng viên; xếp: khớp đầu chữ > gần đúng, rồi theo số ứng viên.
5. HR chọn → chip `[Công ty: Masan Group ✓ gồm công ty con]`. Gợi ý không tự chạy tìm; tìm khi bấm nút/Enter (đúng quyết định 28/11).

| Loại gợi ý | Nguồn |
| --- | --- |
| Chức danh | Danh mục chức danh + bí danh |
| Công ty | Danh mục công ty + bí danh, kèm tập đoàn mẹ |
| Sản phẩm | Tên sản phẩm đã trích từ CV (không trùng), kèm số ứng viên |
| Domain | Bảng domain v0 |

**Gõ cả câu rồi Enter (không chọn gợi ý)**

1. Fold câu; tách đoạn theo dấu `-`, `,`, `|` (mẫu của khách dùng `-`).
2. Trong mỗi đoạn, sinh mọi cụm liên tiếp ≤ 6 chữ; một câu SQL tra tất cả bằng phép `=` trên bí danh đã fold.
3. Chọn cụm dài nhất khớp được, bỏ cụm con bên trong (tránh tách "Giám đốc Kinh doanh" thành hai tiêu chí).
4. Bỏ từ nối: "tại", "ở", "từng", "làm", "at", "in"; "tại"/"ở" gợi ý cụm sau là công ty.
5. Cụm thuộc nhiều loại (ví dụ vừa công ty vừa sản phẩm) → chip hỏi HR chọn loại.
6. Phần không tra được → gợi ý gần đúng ("Có phải Masan?"); vẫn không có → chip "chữ tự do" khớp trigram trên tên gốc (chức danh, công ty, sản phẩm).
7. HR thấy chip, sửa, rồi mới chạy tìm.

**Tìm theo tên / SĐT / email:** nhận dạng theo mẫu (có `@`; dãy ≥ 9 chữ số sau khi bỏ khoảng trắng, dấu chấm, `+84`) hoặc HR chọn chế độ "Tìm theo thông tin cá nhân". Khớp chính xác trên giá trị đã chuẩn hóa; tên khớp theo chữ đã fold. Không xếp hạng, không ghi giá trị vào log.

## 5. Bộ lọc cấp ứng viên

Bốn bộ lọc là danh sách đóng, chọn sẵn, không đoán từ câu gõ. Chỉ dùng để lọc, không vào điểm xếp hạng. Biết là không khớp → loại; không có dữ liệu → nhóm "Chưa rõ".

| Bộ lọc | Giao diện | Quy tắc khớp | Không có dữ liệu |
| --- | --- | --- | --- |
| Tỉnh/TP | Dropdown 34 tỉnh mới, có ô tìm (fold + bí danh: "tphcm", "hcm"); gõ tên tỉnh cũ thì gợi ý tỉnh mới tương ứng; chọn nhiều | Tỉnh mới được mở thành danh sách tỉnh cũ đã sáp nhập (ví dụ TP Hồ Chí Minh → TP HCM cũ, Bình Dương cũ, Bà Rịa–Vũng Tàu cũ). Khớp địa chỉ hiện tại; không có địa chỉ hiện tại → khớp địa điểm của bất kỳ vị trí nào | Chưa rõ |
| Năm sinh | Hai ô "Từ năm" – "Đến năm" | Năm sinh nằm trong khoảng (gồm hai đầu) | Chưa rõ (kể cả CV chỉ ghi tuổi) |
| Giới tính | Nam / Nữ | Bằng giá trị CV ghi | Chưa rõ (không suy từ tên, ảnh) |
| Ngôn ngữ | Chọn nhiều, theo mã ISO | Ứng viên có **tất cả** ngôn ngữ đã chọn; chưa lọc theo trình độ | Chưa rõ khi CV không có mục ngôn ngữ |

- Nguồn tỉnh hiển thị trong kết quả: "Hà Nội" (địa chỉ hiện tại) hoặc "Hà Nội (theo kinh nghiệm)".
- Phần khớp địa điểm theo vị trí chỉ chạy khi trường này được bổ sung vào trích xuất; trước đó, ứng viên không có địa chỉ hiện tại vào nhóm Chưa rõ.
- Bảng quy đổi tỉnh là dữ liệu cố định, nạp bằng migration, có test đủ 63 tỉnh cũ đều có tỉnh mới.

## 6. Query DSL và biên dịch SQL

Frontend gửi chip dưới dạng JSON có ID; backend kiểm tra rồi dịch thành SQL có tham số. Đây là ví dụ minh họa, chưa phải hợp đồng API đã chốt. Không có `mustNot` (không cần loại trừ).

```json
{
  "position": {
    "titles":    {"ids": [40], "equivalent": true},
    "companies": {"ids": [12], "includeGroup": true},
    "products":  {"text": ["omachi"], "domains": ["FMCG"]},
    "freeText":  []
  },
  "filters": {
    "provinces": ["HCM"],
    "birthYear": {"from": 1978, "to": 1988},
    "gender": "FEMALE",
    "languages": ["en"]
  },
  "limit": 30
}
```

- Trong một loại, nhiều giá trị là **HOẶC** (nhiều chức danh thay thế); giữa các loại là **VÀ**.
- Mọi tiêu chí trong `position` khớp trên **cùng một dòng vị trí**.
- Nhóm tương đương lấy `FUNCTION_CODES` + `SENIORITY_CODE` từ mục danh mục của chức danh HR chọn, so với mã trên dòng kinh nghiệm.
- Chip domain (ví dụ FMCG) khớp `DOMAIN_CODE` của sản phẩm **hoặc** mã ngành của vị trí (`INDUSTRY_CODES`), vì hai bảng mã trùng nhiều tên (FMCG, FOOD_BEVERAGE, LOGISTICS…) và sản phẩm hiện còn thiếu nhiều — đề xuất, cần chốt.
- Backend kiểm tra: ID tồn tại đúng loại, tối đa ~10 chip, khoảng năm hợp lệ, `limit` ≤ 50.

Phần khớp vị trí dịch thành truy vấn con trên bảng vị trí, tính luôn mức khớp cho từng dòng (phác thảo):

```sql
SELECT e."CANDIDATE_ID", e."ID" AS experience_id,
  CASE WHEN e."TITLE_ID" = ANY(:titleIds) THEN 'EXACT'
       WHEN e."FUNCTION_CODES" ?| :functionCodes
        AND e."SENIORITY_CODE" = ANY(:seniorityCodes) THEN 'EQUIVALENT' END AS title_match,
  CASE WHEN e."COMPANY_ID" = ANY(:companyIds) THEN 'DIRECT'
       WHEN c."PARENT_ID"  = ANY(:companyIds) THEN 'GROUP' END AS company_match,
  (SELECT max(word_similarity(:product, p."NAME_FOLDED"))
     FROM "CANDIDATE"."EXPERIENCE_PRODUCTS" p
    WHERE p."EXPERIENCE_ID" = e."ID" AND NOT p."DELETED") AS product_sim,
  EXISTS (SELECT 1 FROM "CANDIDATE"."EXPERIENCE_PRODUCTS" p
           WHERE p."EXPERIENCE_ID" = e."ID" AND NOT p."DELETED") AS has_products
FROM "CANDIDATE"."EXPERIENCES" e
LEFT JOIN "CATALOG"."ENTRIES" c ON c."ID" = e."COMPANY_ID"
WHERE NOT e."DELETED"
  AND (e."TITLE_ID" = ANY(:titleIds)
       OR (e."FUNCTION_CODES" ?| :functionCodes AND e."SENIORITY_CODE" = ANY(:seniorityCodes)))
  AND (e."COMPANY_ID" = ANY(:companyIds) OR c."PARENT_ID" = ANY(:companyIds))
```

Tên cột đã đối chiếu V15/V18 tại @594952b; đây vẫn là phác thảo, chưa đo hiệu năng. Sau đó gom dòng khớp về nhóm vị trí (`ExperienceGroups`) và theo ứng viên (giữ nhóm tốt nhất), nối bộ lọc cấp ứng viên trên `SEARCH.CANDIDATE_INDEX`, rồi phân nhóm và xếp hạng.

## 7. Xếp hạng và nhóm kết quả

Kết quả chia 3 nhóm theo thứ tự cố định; trong mỗi nhóm mới so điểm. Nhờ vậy người thiếu tiêu chí không bao giờ đứng trên người khớp đủ.

| Thứ tự | Nhóm | Điều kiện |
| --- | --- | --- |
| 1 | Khớp đúng | Có một vị trí khớp đúng chức danh (ID hoặc bí danh) + mọi tiêu chí vị trí khác; mọi bộ lọc khớp với dữ liệu có thật |
| 2 | Tương đương | Như nhóm 1 nhưng chức danh chỉ khớp cùng nhóm nghề + cấp bậc; hiển thị nhãn "tương đương" |
| 3 | Chưa rõ | Không trái tiêu chí nào nhưng thiếu dữ liệu ở ít nhất một tiêu chí; ghi rõ thiếu gì. Trong nhóm vẫn xếp khớp đúng trước tương đương |

**Loại hẳn** khi biết là không khớp: ví dụ tỉnh ghi Đà Nẵng mà HR lọc Hà Nội, hoặc vị trí có danh sách sản phẩm nhưng không sản phẩm nào đạt ngưỡng. Vị trí **không có** sản phẩm nào → Chưa rõ, vì dữ liệu sản phẩm mới trích được 39–67% (bench).

**Điểm trong nhóm** = trung bình các tiêu chí vị trí HR đã nhập, trọng số ban đầu bằng nhau, sẽ chỉnh bằng bộ câu hỏi chuẩn:

| Tiêu chí | Mức khớp → điểm |
| --- | --- |
| Chức danh | Đúng ID hoặc bí danh 1,0 (tương đương đã tách thành nhóm riêng) |
| Công ty | Trực tiếp 1,0 · qua tập đoàn mẹ 0,7 |
| Sản phẩm | Độ giống trigram cao nhất (0–1), từ ngưỡng trở lên |
| Domain | Khớp mã 1,0 |
| Chữ tự do | Độ giống trigram trên tên gốc |

- **Điểm ứng viên = điểm của vị trí tốt nhất**, không cộng từ nhiều vị trí.
- Giới tính, năm sinh, tỉnh, ngôn ngữ chỉ lọc, không cộng điểm.
- Bằng điểm → xếp theo ID ứng viên để phân trang ổn định; con trỏ trang = (nhóm, điểm, ID), mở rộng từ `SearchCursor` hiện có.
- Ngưỡng trigram và điểm 0,7 cho tập đoàn mẹ là giá trị khởi đầu, sẽ chỉnh khi đo.

## 8. Giải thích kết quả và evidence

Mỗi kết quả nói rõ khớp ở vị trí nào, khớp kiểu gì, và cho xem đoạn trích nguyên văn từ CV (evidence đã lưu theo vị trí ký tự).

Ví dụ một dòng kết quả (dữ liệu tự bịa):

> **Khớp đúng** · Giám đốc Kinh doanh @ DR-WIN (Masan Group) · 2021–2024
> Công ty: qua tập đoàn mẹ · Sản phẩm: "Omachi" (gần đúng 0,86) · TP Hồ Chí Minh (địa chỉ hiện tại) · Xem trích đoạn

| Trường trả về | Nội dung |
| --- | --- |
| `group` | EXACT / EQUIVALENT / UNKNOWN |
| `bestExperience` | ID vị trí, công ty, chức danh, thời gian |
| `matches[]` | Từng tiêu chí: loại, kiểu khớp (EXACT, ALIAS, GROUP, EQUIVALENT, FUZZY), điểm, tham chiếu evidence |
| `unknown[]` | Tiêu chí thiếu dữ liệu (sản phẩm, tỉnh, năm sinh, giới tính, ngôn ngữ) |
| `aiSuggested` | `true` khi liên kết danh mục do AI đề xuất, chưa ai duyệt → nhãn "AI đề xuất" |
| `score` | Điểm trong nhóm |

Evidence chỉ mở qua API có kiểm tra quyền như trang chi tiết ứng viên; kết quả tìm chỉ trả tham chiếu, không trả cả đoạn văn.

## 9. Cập nhật chỉ mục và vận hành

Dữ liệu vị trí đọc thẳng bảng gốc nên luôn mới; chỉ phần tính sẵn (`CANDIDATE_INDEX`, `SUGGESTIONS`) cần cập nhật.

| Sự kiện | Cập nhật |
| --- | --- |
| Publish mapping mới / HR sửa hồ sơ | Dựng lại dòng CANDIDATE_INDEX của ứng viên đó (cơ chế `SearchCandidateListener` đã có) |
| Danh mục đổi (thêm bí danh, đổi tập đoàn mẹ) | Làm mới SUGGESTIONS; ứng viên liên quan dựng lại theo lô |
| Hằng đêm | Chạy đối soát (`SearchNightlyJob` đã có), cập nhật số ứng viên trong SUGGESTIONS |
| Xóa CV / xóa mềm | Xóa dòng chỉ mục và gợi ý liên quan |

- **Chuyển đổi an toàn:** API mới chạy sau cờ cấu hình; API cũ (D4a) giữ để so và quay lại.
- **Log:** chỉ ghi số đếm, thời gian, loại chip; không ghi câu tìm, tên, SĐT, email, nội dung CV.
- **Hiệu năng mục tiêu:** p95 dưới 1 giây cho tìm kiếm, dưới 150 ms cho gợi ý (đề xuất, cần đo trên dữ liệu giả 100k CV).

## 10. Đo chất lượng và nghiệm thu

Bản mới chỉ được coi là tốt hơn khi đo trên cùng bộ câu hỏi và thắng mốc D4a.

**Bộ câu hỏi chuẩn (tự bịa):** 30–50 câu theo 3 mẫu của khách, bối cảnh headhunter vị trí lương 50–200 triệu/tháng (Giám đốc kinh doanh ngành FMCG, CFO, Giám đốc nhà máy, Head of Marketing…). Mỗi câu có danh sách ứng viên đúng và mức liên quan (2 = rất đúng, 1 = chấp nhận được). Bộ hồ sơ giả cho agent test; chủ dự án chạy thêm trên dữ liệu thật, agent chỉ nhận số tổng hợp.

| Chỉ số | Ý nghĩa | Mục tiêu đề xuất |
| --- | --- | --- |
| Precision@10 | Trong 10 kết quả đầu có bao nhiêu người đúng | Cao hơn mốc D4a |
| nDCG@10 | Người đúng nhất có nằm trên cùng không | Cao hơn mốc D4a |
| Recall@30 | Trong số người đúng, bao nhiêu người lọt top 30 | Cao hơn mốc D4a |
| Khớp chéo | Số kết quả ghép tiêu chí từ hai vị trí khác nhau | 0 |
| p95 thời gian | Tìm / gợi ý | < 1 s / < 150 ms |

| Ca kiểm thử bắt buộc | Kết quả mong đợi |
| --- | --- |
| Chức danh ở công ty A, công ty B cần tìm ở vị trí khác | Không khớp |
| Sản phẩm nằm ở vị trí khác | Không khớp |
| Tìm tập đoàn mẹ | Ra công ty con, xếp dưới; tắt chip thì không ra |
| Chọn TP Hồ Chí Minh | Ra ứng viên ở Bình Dương cũ |
| Thiếu năm sinh khi lọc năm sinh | Nằm nhóm Chưa rõ, ghi "thiếu năm sinh" |
| Gõ sai "massan" | Gợi ý Masan |
| Chức danh chỉ cùng nhóm nghề + cấp bậc | Nhóm Tương đương, dưới nhóm Khớp đúng |
| Tìm SĐT viết `0909.123.456` và `+84 909 123 456` | Cùng ra một ứng viên |
| Một ứng viên 2 CV có cùng vị trí | Ra một lần, không trùng |

## 11. Phụ thuộc và ngoài phạm vi

| Phụ thuộc | Trạng thái @594952b | Ảnh hưởng nếu chưa có |
| --- | --- | --- |
| V3 D2/D3: ghi dữ liệu vào EXPERIENCE_PRODUCTS, LANGUAGES… | Bảng đã có, slice ghi dữ liệu chưa merge | Chưa tìm được sản phẩm/domain, chưa lọc ngôn ngữ |
| V3 F: OCR lại + remap v3 cho CV cũ | Chưa merge | CV đã nhập chưa có sản phẩm, ngôn ngữ |
| Bảng quy đổi 63 → 34 tỉnh | Đề xuất, làm trong phase search | Chưa lọc tỉnh mới được |
| Bí danh chức danh Việt–Anh, viết tắt | Đề xuất (soạn một lần + embedding/LLM offline gợi ý) | Autocomplete và phân tích câu bỏ sót |
| Địa điểm theo vị trí | Chưa trích | Lọc tỉnh chỉ dùng địa chỉ hiện tại |
| Dữ liệu giả 100k CV | Chưa có | Chưa đo được hiệu năng |

**Ngoài phạm vi:** số năm kinh nghiệm, "đang làm"; kỹ năng, học vấn, chứng chỉ; dán JD; AI hiểu câu và AI xếp lại top 30; phân loại sản phẩm; embedding chạy trên VPS; phân quyền chi tiết; tiêu chí loại trừ.

## 12. Phụ lục: thay đổi nguyên tắc lọc giới tính/năm sinh

Theo quyết định 02/12/2026, nguyên tắc cũ "không lọc theo giới tính hoặc tuổi" nằm ở `docs/adr/ADR-0001-search-normalization.md` (dòng 52), `docs/search/search-api.md` (dòng 71) và `docs/search/search-d0-adr-brief.md`. `AGENTS.md` không có câu này. Ghi quyết định mới bằng ADR mới (ADR-0002, thay thế phần lọc của ADR-0001) thay vì sửa ADR cũ, rồi cập nhật `search-api.md` khi API mới ra. Nội dung:

```markdown
- Giới tính và năm sinh: được dùng làm BỘ LỌC do HR chủ động chọn trong search
  (quyết định chủ dự án 02/12/2026). KHÔNG dùng để tính điểm hoặc xếp hạng,
  KHÔNG gửi cho AI khi AI xếp hạng/đánh giá ứng viên.
- Không suy đoán: giới tính chỉ lấy khi CV ghi rõ (không suy từ tên, ảnh);
  năm sinh chỉ lấy từ ngày sinh trên CV (CV chỉ ghi tuổi → không xác định).
  Thiếu dữ liệu → nhóm "Chưa rõ", không loại ứng viên.
- Không ghi nhật ký người dùng bộ lọc này (quyết định chủ dự án).
- Dữ liệu nhạy cảm khác (sức khỏe, tôn giáo, dân tộc, tình trạng hôn nhân, ảnh)
  vẫn KHÔNG dùng để lọc hoặc xếp hạng.
```

## 13. Câu hỏi mở

- Vị trí có sản phẩm nhưng không khớp: loại hẳn (đề xuất) hay đưa vào Chưa rõ vì dữ liệu sản phẩm còn thiếu?
- Chip domain khớp cả mã ngành của vị trí (`INDUSTRY_CODES`) hay chỉ domain của sản phẩm?
- Phase search bắt đầu trước hay sau khi V3 D2/D3/F merge? Lõi chức danh + công ty + bộ lọc làm được ngay; sản phẩm, ngôn ngữ cần D2/D3.
- Trường địa điểm theo vị trí: bổ sung trong phase trích xuất nào?
- Ngôn ngữ: cần lọc theo trình độ (IELTS, "thành thạo") ở giai đoạn sau không?
- Phân quyền: chủ dự án mô tả sau phase search.
