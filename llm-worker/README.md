# Lõi trích xuất CV bằng LLM — L1a/L1b

Package Python độc lập theo src layout, chỉ dùng thư viện chuẩn. L1a cung cấp lõi
trích xuất; L1b thêm Ollama local, CLI batch, gold và so khớp tổng hợp, được chủ
dự án duyệt trong chat ngày 12/11/2026.

## Kiến trúc

`ocr_input` đọc OCR JSON UTF-8 strict, tối đa 8 MiB; `segmenter` tạo header và
khối kinh nghiệm giữ offset gốc. `contacts` lấy email/điện thoại/URL bằng regex.
`prompts` đóng khung dữ liệu không tin cậy; `LlmProvider` trả JSON thô.
`validate` kiểm kiểu/cấu trúc nghiêm, chuẩn hóa date và yêu cầu giá trị nằm trong
quote; `evidence` định vị chính xác hoặc chỉ khác khoảng trắng. `pipeline.extract`
gộp kết quả, giới hạn số khối và khử kinh nghiệm trùng.

Dùng `PYTHONPATH=src`, import `parse_document`, `extract` từ `cv_compass_llm`
và `FakeProvider` từ `cv_compass_llm.providers`. Provider giả nhận danh sách
JSON string/dict hoặc `ProviderError`; dict đơn là một response.
Personal response có root `personal`; experience response có root `experiences`.
Schema từng loại nằm trong `schema.py`; parser JSON nghiêm dùng chung ở `json_strict.py`.

Các dataclass frozen giữ dữ liệu trong bộ nhớ. `ExtractionResult.to_dict()`
trả cấu trúc có thể truyền cho `json.dumps`. Evidence dùng chỉ số ký tự Python
trên nguyên bản của từng trang; mọi giá trị bị loại đều có issue với tên field
cố định, không chứa nội dung đầu vào. Date trong kinh nghiệm dùng YYYY/YYYY-MM;
ongoing chỉ phản ánh từ khóa nguồn, không xác nhận người đó còn làm việc hôm nay.

## Chạy kiểm chứng

Trong PowerShell tại `llm-worker/`:

```powershell
$env:PYTHONPATH='src'
py -3.14 -m unittest discover -s tests -v
```

Nếu Ruff đã được provision, dùng `ruff format --check src tests` và
`ruff check src tests`. Không cài dependency hay công cụ để chạy package.
`ruff.toml` sao chép nguyên bản từ worker, không thay đổi cấu hình dùng chung.

## Provider API cho bench (L7)

`CVC_LLM_PROVIDER` nhận `ollama`, `openai`, `anthropic`. Cấu hình Ollama hiện có
giữ nguyên hành vi. `CVC_LLM_MODEL` vẫn bắt buộc; `gpt-6-luna` là model
OpenAI trong `.env.example`; `claude-haiku-5-5` là model Anthropic ví dụ cho bench.
`pull`, `normalize`, `bench-norm`, `check` chỉ nhận API khi
`CVC_LLM_ALLOW_API=true`; mặc định `false` giữ lỗi `INVALID_PROVIDER` cũ.
Chỉ chủ dự án bật cờ này: bật là gửi nội dung CV tới OpenAI/Anthropic.
Cờ nhận `true`/`false` không phân biệt hoa thường; giá trị khác trả `INVALID_ALLOW_API`.
Thứ tự ưu tiên cùng các key khác: CLI → môi trường → dotenv; `bench-norm` dùng
snapshot `--config` → môi trường, không đọc dotenv mặc định.
`run` và `bench` giữ quyền dùng API hiện có, không yêu cầu cờ này.

**Cảnh báo: lệnh bench dưới đây gửi toàn văn CV tới dịch vụ ngoài.
Chỉ chủ dự án chạy trên dữ liệu đã duyệt.** Trong phát triển/test chỉ dùng
opener giả lập và dữ liệu tổng hợp, không gọi API thật.

| Biến | OpenAI | Anthropic |
| --- | --- | --- |
| `CVC_LLM_PROVIDER` | `openai` | `anthropic` |
| Key | `OPENAI_API_KEY` | `ANTHROPIC_API_KEY` |
| `CVC_LLM_REASONING_EFFORT` | `none` (mặc định), `low`, `medium`, `high` | `low` (mặc định), `medium`, `high` |
| `CVC_LLM_MAX_OUTPUT_TOKENS` | `4000` cho extraction, `2000` cho normalize khi trống | `4000` cho extraction, `2000` cho normalize khi trống |

Ollama yêu cầu `CVC_LLM_REASONING_EFFORT` trống. Giá trị không hợp lệ trả
`INVALID_REASONING_EFFORT`. Không có cờ CLI cho API key. Chỉ key của provider
đang chọn được giữ trong config; key không xuất hiện trong repr hay thông báo lỗi.
Key chỉ nhận ký tự ASCII `0x21–0x7E`, dài tối đa 512 ký tự, không có khoảng trắng.
Key nhận từ môi trường hoặc dotenv như `run`/`bench`; môi trường thắng dotenv,
snapshot bench ghi đè môi trường. Không commit key hay file `.env` thật.

Đặt key qua biến môi trường tiến trình, tương thích Windows PowerShell 5.1:

```powershell
$apiKeySecure = Read-Host 'OPENAI_API_KEY' -AsSecureString
$apiKeyPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($apiKeySecure)
try {
  $env:OPENAI_API_KEY = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($apiKeyPtr)
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($apiKeyPtr)
  $apiKeySecure.Dispose()
}
$apiKeySecure = Read-Host 'ANTHROPIC_API_KEY' -AsSecureString
$apiKeyPtr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($apiKeySecure)
try {
  $env:ANTHROPIC_API_KEY = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($apiKeyPtr)
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($apiKeyPtr)
  $apiKeySecure.Dispose()
}
```

Key chỉ được đặt cho phiên PowerShell này; tiến trình con khởi chạy từ phiên
sẽ kế thừa key. Xóa khỏi môi trường phiên sau khi dùng:

```powershell
Remove-Item Env:OPENAI_API_KEY
Remove-Item Env:ANTHROPIC_API_KEY
```

Hoặc dùng env-file riêng đã được gitignore; không đặt key thật vào file example,
command line hay commit. Với `run`, thứ tự là môi trường tiến trình > env-file;
với `bench --config`, giá trị file ưu tiên hơn môi trường, nhưng key trống
trong file sẽ lấy từ môi trường. `.env.example` chỉ có placeholder cho key.

| Tham số | Hành vi với provider API |
| --- | --- |
| `CVC_LLM_BASE_URL` | Bỏ qua; URL HTTPS cố định của nhà cung cấp |
| `CVC_LLM_KEEP_ALIVE` | Bỏ qua |
| `CVC_LLM_NUM_CTX` | Bỏ qua; provider không có context Ollama |
| `CVC_LLM_CTX_GUARD` | Ép `false`, không chạy guard Ollama |
| `CVC_LLM_TEMPERATURE` | Không gửi; Haiku 5.5 từ chối giá trị khác mặc định |
| `CVC_LLM_THINK` | Không gửi; OpenAI dùng reasoning effort, Anthropic đặt thinking disabled |

Transport dùng urllib chuẩn, tắt proxy và redirect, giới hạn response 4 MiB.
Mỗi lượt dùng timeout cấu hình (hoặc timeout riêng của call). HTTP `429` và
`5xx` retry tối đa 3 lần sau lượt đầu, chờ `1/2/4` giây; `Retry-After` là số
nguyên giây không âm sẽ thay khoảng chờ, giới hạn 30 giây. Lỗi khác không retry.
Body lỗi không được đưa vào thông báo.

| Mã lỗi | Ý nghĩa |
| --- | --- |
| `MISSING_API_KEY` | Chưa đặt key cho provider đang chọn |
| `INVALID_API_KEY` | Key vượt giới hạn hoặc chứa ký tự không hợp lệ |
| `INVALID_REASONING_EFFORT` | Effort không thuộc tập giá trị của provider |
| `API_HOST_NOT_ALLOWED` | URL không phải HTTPS với host và cổng được phép của provider |
| `API_HTTP_<code>` | HTTP lỗi, gồm cả redirect `3xx` bị từ chối |
| `API_TIMEOUT` | Timeout trực tiếp hoặc qua URLError |
| `API_UNREACHABLE` | Lỗi kết nối/OS khác |
| `API_BAD_RESPONSE` | JSON sai/quá lớn, thiếu text, refusal hoặc lỗi giao thức HTTP |

OpenAI gửi schema bản sao giữ nguyên, dùng structured output strict và
`store=false`. Anthropic gửi bản sao đã bỏ giới hạn độ dài/số phần tử/số học
không hỗ trợ; pipeline vẫn validate bằng schema đầy đủ ban đầu. Response bị
cắt vì giới hạn output vẫn trả text đã có với `done_reason=length` để pipeline
xử lý. O8 fallback dùng cùng provider/key/effort và chỉ thay model.

Ví dụ tại `llm-worker/`: dùng file env Ollama dành cho bench hiện có cho `qwen`
(thay `C:\cv-compass-private\qwen.env` bằng vị trí file đó, chỉ có key trong
allowlist `BENCH_ENV_KEYS`). Tự tạo env-file riêng cho `luna`/`haiku` (chỉ key trong allowlist) nếu chưa có,
lấy `.env.example` làm gốc cho `luna` và bỏ các khóa ngoài allowlist bench (`CVC_LLM_BACKEND_URL`, `CVC_NORM_BATCH`), nếu không sẽ lỗi `BENCH_INVALID_CONFIG_KEY`; không sửa hay ghi đè file cấu hình hiện có.
`C:\cv-compass-private` là thư mục dữ liệu riêng do chủ dự án chuẩn bị;
thư mục output phải mới/rỗng theo quy tắc bench.

```powershell
$env:PYTHONPATH='src'
py -3.14 -m cv_compass_llm bench `
  --input C:\cv-compass-private\ocr --gold C:\cv-compass-private\gold `
  --output C:\cv-compass-private\bench-l7-01 `
  --config qwen=C:\cv-compass-private\qwen.env `
  --config luna=.env.luna --config haiku=.env.haiku `
  --repeat 1 --warmup 0
```

Mỗi lượt repeat/warmup gọi API lại và tính phí.

Bench in `prompt_tokens`, `output_tokens`, `reasoning_tokens`,
`cached_input_tokens`, `cache_write_tokens` dưới dạng `.count`, `.average` và
`.total`. OpenAI cung cấp reasoning và cached input; Anthropic cung cấp cache
read và cache creation tương ứng hai metric cache. Chỉ ghi khi API trả số
nguyên từ 0 tới `2**53`; thiếu số thì không tính vào mẫu số trung bình.
Không có mẫu thì `.count`/`.total` là 0 và `.average` là `null`.
Với response không có text hợp lệ, usage chỉ được tính khi response
incomplete/max_tokens, kể cả text rỗng; refusal/response lỗi không ghi token
(vẫn có thể bị tính phí).
`total_ns` đo toàn lời gọi API, gồm retry và backoff.

Bench không đếm được token của lời gọi hết giờ (timeout không có usage), nên
`.total` có thể thấp hơn số token thực tế bị tính phí. Khuyến nghị đặt rõ
`CVC_LLM_MAX_OUTPUT_TOKENS` theo ngân sách. Khi trống, factory CLI dùng 4000
cho extraction (`run`/`bench`), 2000 cho đường `normalize`; cấu hình rõ ràng
luôn thắng mặc định. Ollama giữ hành vi cũ: không gửi `num_predict` khi trống.
Quyền dùng API cho normalize vẫn theo giới hạn provider của lệnh hiện tại.

## O8 — Model dự phòng sau cờ

`CVC_LLM_FALLBACK_MODEL` mặc định trống: không gọi model dự phòng, giữ nguyên
prompt, schema, validation và đường lỗi provider hiện có. Đặt thành tag model
Ollama local để bật cascade cho `run`, `bench` và `pull`; model dự phòng dùng cùng
cấu hình với model chính, chỉ thay model. Hai khóa này cũng thuộc allowlist của
file cấu hình `bench`:

```dotenv
CVC_LLM_FALLBACK_MODEL=qwen3:4b
CVC_LLM_FALLBACK_DROP_RATIO=0.3
```

Sau model chính, `fallback_reasons(result, document)` trả các mã theo thứ tự:
`INVALID_JSON` (có `LLM_INVALID_JSON`), `NO_EXPERIENCE` (không có kinh nghiệm hợp
lệ khi nhận diện chắc chắn heading kinh nghiệm), `NO_FULLNAME` (thiếu field
`fullName`), `DROP_RATIO` (tỷ lệ mục kinh nghiệm bị loại ≥ ngưỡng > 0 và ≤ 1, mặc định
0.3; chỉ xét khi tổng số mục hợp lệ và bị loại > 0). Mục bị loại được đếm một lần
qua `EXPERIENCE_WITHOUT_ROLE`, kể cả khi có nhiều lỗi `QUOTE_NOT_FOUND` đi kèm;
lỗi quote chỉ làm mất một field của mục còn hợp lệ không được tính là loại cả mục.
Có `PROVIDER_ERROR` thì không kích hoạt dự phòng, giữ đường lỗi hạ tầng hiện tại.
Ngưỡng 0 hoặc ngoài khoảng hợp lệ trả lỗi cấu hình `INVALID_FALLBACK_DROP_RATIO`.

Khi bật cả `CVC_LLM_CTX_GUARD=true` và model dự phòng, có issue
`CONTEXT_OVERFLOW` ở bất kỳ field nào hoặc `WHOLE_TOO_LONG` thì không chạy model
dự phòng, kể cả khi đồng thời thiếu field hoặc mục kinh nghiệm. Các lỗi chất lượng
khác giữ tiêu chí O8; guard tắt vẫn có thể chạy dự phòng khi có `WHOLE_TOO_LONG`
do ước lượng vượt tier. Khi chưa cấu hình model dự phòng, metadata candidate giữ
hành vi cũ.

Nếu có lý do và cờ bật, worker chạy lại toàn bộ CV bằng model dự phòng, dùng toàn
bộ kết quả đó kể cả khi vẫn kém; không lặp và không trộn hai kết quả. Provenance
model cố định từ lúc khởi động là `<chính>+fallback:<dự phòng>` (ví dụ
`qwen3:1.7b+fallback:qwen3:4b`), giống nhau lúc claim và submit. Chuỗi ghép phải
khớp `[A-Za-z0-9._:/@+-]{1,128}`, nếu không sẽ lỗi `INVALID_FALLBACK_MODEL` khi
nạp cấu hình. Cờ trống giữ provenance cũ.

Khi cascade bật, log `pull` tại `extraction_done` có `cascade=yes|no` và
`cascade_reason=<mã,…>` (`NONE` khi không chạy dự phòng), đồng thời giữ
`fallback=blocks` khi có `WHOLE_TOO_LONG`. Cờ trống không thêm hai key cascade.
Tổng hợp `pull` đếm
`fallbacks` và `fallback_reason.<mã>`; `run-summary.json` có `fallbacks` và
`fallback_reasons` đếm số CV theo từng lý do. Số lượt gọi và metrics của `run`/
`bench` bao gồm cả hai model; `bench --parallel` giữ provider riêng cho mỗi luồng.

File `<stem>.result.json` local có thêm `fallbackCandidate: [mã,…]` khi cascade
bật hoặc kết quả chính có lý do kém; khi đã cascade, danh sách vẫn ghi lý do của
model chính. Metadata này không gửi backend. `run --only-fallback-candidates
<run-dir>` đọc các `*.result.json` của lượt trước, chọn danh sách không rỗng,
đối chiếu tên `<stem>` với `<stem>.json` trong `--input`, rồi áp dụng `--limit`.
Thiếu metadata được coi là không đánh dấu. Khi dùng tùy chọn này,
`run-summary.json` thêm `selected_fallback_candidates` đếm số CV được chọn sau
`--limit` (lượt cũ không có metadata thì bằng 0); bỏ qua file symlink ở cả kết
quả lượt trước và OCR được chọn. Output phải là thư mục mới/rỗng như
`run`, tách khỏi OCR, repo và thư mục lượt trước; không sửa nguồn hoặc kết quả cũ.

Với `--only-fallback-candidates`, khi guard bật và có model dự phòng, kết quả cũ
có candidate không rỗng nhưng chứa issue `CONTEXT_OVERFLOW` hoặc `WHOLE_TOO_LONG`
bị loại trước `--limit`. `run-summary.json` luôn thêm `skipped_overflow` đếm số CV
bị loại, kể cả bằng 0. Khi bộ lọc này bật, `issues` phải là list các dict; sai cấu
trúc trả lỗi `INVALID_FALLBACK_CANDIDATES`. Guard tắt, model dự phòng trống hoặc
không dùng tùy chọn này thì giữ cách chọn cũ và không thêm key `skipped_overflow`.

Với VRAM 4 GB, nếu hai model không cùng vừa bộ nhớ, mỗi lần đổi model Ollama phải
nạp lại model, có thể làm cascade chậm hơn. Khuyên chạy dự phòng theo lô: lượt đầu
dùng model nhỏ và cờ trống để ghi các CV kém, sau đó chạy model lớn cho danh sách
đã đánh dấu. Không dùng `CVC_LLM_KEEP_ALIVE=-1` cùng cascade vì giữ model vô hạn
có thể làm tăng áp lực bộ nhớ và chi phí đổi model.

```powershell
$env:CVC_LLM_MODEL='qwen3:1.7b'
$env:CVC_LLM_FALLBACK_MODEL=''
py -3.14 -m cv_compass_llm run --input C:\cv-compass-synthetic\ocr --output C:\cv-compass-synthetic\run-small
$env:CVC_LLM_MODEL='qwen3:4b'
py -3.14 -m cv_compass_llm run --input C:\cv-compass-synthetic\ocr --only-fallback-candidates C:\cv-compass-synthetic\run-small --output C:\cv-compass-synthetic\run-large
```

Chỉ bật cascade sau khi `bench` trên bộ gold tổng hợp đã xác nhận giữ độ chính xác
và nhanh hơn. Test kỹ thuật không thay thế phép đo này.

## Privacy

Chỉ dùng fixture tổng hợp, không tên/người/công ty thật. Không print/log CV,
prompt, model output, exception của provider hay đường dẫn nguồn. Chỉ gửi dữ liệu
tới provider đã chọn và backend nội bộ được cấu hình cho `pull`; API của
`pull`/`normalize` cần chủ dự án bật `CVC_LLM_ALLOW_API=true`. Ollama chỉ dùng
HTTP loopback, không proxy và không theo redirect.
FakeProvider giữ prompt trong bộ nhớ chỉ để test. Bên gọi chịu trách nhiệm
giới hạn vòng đời dữ liệu và không ghi/public hóa prompt đã ghi nhận. OCR gốc không
bao giờ bị sửa hoặc xóa, kể cả khi đọc/parse/trích xuất thất bại. Gender chỉ để hiển
thị, không dùng lọc hay xếp hạng.

## Quyết định thiết kế

- Evidence chỉ có một page: quote trải qua nhiều trang bị loại với QUOTE_NOT_FOUND;
  không nối trang để tạo evidence giả. Quote nhiều dòng cùng trang được hỗ trợ.
- Summary chỉ giữ giá trị nguyên văn có trong quote; không tạo bản tóm tắt.
  Title/company/location/fullName/summary cho phép khớp không phân biệt hoa thường
  và gộp khoảng trắng, nhưng luôn lưu đoạn nguyên văn từ nguồn; không so khớp mờ hay bỏ dấu.
  Casefold/lower chỉ dùng khi giữ độ dài từng ký tự; NFC chỉ dùng khi giữ độ dài.
  dateOfBirth nhận ngày đầy đủ hợp lệ lịch và chuẩn hóa thành YYYY-MM-DD;
  D/M/YYYY, D-M-YYYY, D.M.YYYY đọc ngày trước. Nếu ngày và tháng đều ≤ 12,
  giữ giá trị kèm DOB_DAY_FIRST_ASSUMED. YYYY/YYYY-MM và các dạng tháng/năm
  được chuẩn hóa nhưng không suy ra phần ngày/tháng còn thiếu; năm hai chữ số bị loại.
- Date khác độ chính xác được so theo khoảng có thể có; cùng năm không suy ra tháng.
  Khi period không hợp lệ, bỏ cả start/end/ongoing và evidence period, giữ role/company.
- Trong mode `blocks`, dòng đơn dài hơn 6000 ký tự không thể cắt ở ranh giới dòng: bỏ dòng đó và sinh
  BLOCK_LINE_TOO_LONG. Không ép cắt giữa dòng hoặc gửi khối vượt giới hạn.
- Gender chỉ được giữ khi quote có biên token và dòng OCR gốc là giá trị đứng riêng
  hoặc nhãn Giới tính/Gender với dấu hai chấm hoặc gạch nối; không suy từ tên/địa danh.

## E6 — Header cá nhân và ranh giới công việc

Trong mode `blocks`, header lấy từ trang đầu tiên trong ba trang `ok` đầu có
email/điện thoại theo regex contacts hoặc nhãn thông tin cá nhân; nếu không có,
dùng trang `ok` đầu tiên. Header luôn giữ tối đa 3000 ký tự từ đầu trang đã chọn.
`fullName` là tiêu đề chung (`curriculum vitae`, `cv`, `resume`, `résumé`,
`sơ yếu lý lịch`, `lý lịch`) sau casefold và gộp khoảng trắng bị loại với
`QUOTE_NOT_FOUND` field `fullName`, áp dụng cả blocks và whole.

Khi khối kinh nghiệm vượt 6000 ký tự, ưu tiên cắt trước ranh giới công việc gần
nhất phía trước: dòng có date kèm dấu/từ chỉ khoảng, từ present hoặc mở đầu bằng
`From`/`Từ`. Nếu không có ranh giới phù hợp, cắt theo dòng như cũ; không khối nào
vượt 6000 ký tự và không lặp dòng giữa các khối. Offset và nội dung nguồn giữ nguyên.

## L1b — Ollama local và CLI batch

Chạy từ `llm-worker/`, với Ollama local và model đã được chuẩn bị riêng. Ví dụ
dưới đây dùng các thư mục dữ liệu tổng hợp ngoài repo; mỗi lượt `run` cần output
mới hoặc rỗng, nằm ngoài repo và tách khỏi input:

CLI tìm repo chứa package bằng cách đi lên từ vị trí package tới `.git` (file hoặc
thư mục). Nếu không tìm thấy, `run` và `draft-gold` từ chối mọi output với
`UNSAFE_OUTPUT` (fail-closed), kể cả khi output ngoài thư mục package. Vì vậy bản
sao `git archive` không có `.git` không dùng để chạy hai lệnh ghi này. Test hàm lõi
truyền `repo_root` là repo giả trong thư mục tạm; test CLI patch hàm tìm repo.
CLI không cung cấp tùy chọn hay biến môi trường để đổi ranh giới repo.

```powershell
$env:PYTHONPATH='src'
py -3.14 -m cv_compass_llm run --input C:\cv-compass-synthetic\ocr --output C:\cv-compass-synthetic\run-01 --limit 10
py -3.14 -m cv_compass_llm draft-gold --results C:\cv-compass-synthetic\run-01 --output C:\cv-compass-synthetic\gold
py -3.14 -m cv_compass_llm compare --results C:\cv-compass-synthetic\run-01 --gold C:\cv-compass-synthetic\gold --json
```

`run` đọc `*.json` trực tiếp trong input theo thứ tự tên, không đi vào thư mục con.
`--limit` không bắt buộc; giá trị 0 tạo lượt rỗng. `--max-blocks` mặc định 20.
Mỗi file tạo `<stem>.result.json` (kết quả có evidence và `seconds`) hoặc
`<stem>.error.json` (chỉ mã lỗi đọc/parse OCR), rồi tiếp tục file kế tiếp.
`run-summary.json` chứa `files`, `ok`, lỗi và `issues` theo mã, `issues_by_field`
theo `code.field` (chỉ `code` khi field là null), `total_seconds`,
`average_seconds`, `provider`, `prompt_version`, `mode`, `whole_fallbacks`. Thời gian tổng/trung bình của
lượt batch gồm cả file lỗi và ghi artifact; `seconds` của result đo đọc/trích xuất
trước khi ghi file. Lỗi provider vẫn theo contract L1a: issue `PROVIDER_ERROR`,
không làm hỏng cả file. Lỗi HTTP cụ thể có mã cố định ở ranh giới provider.

Provider nhận `http://127.0.0.1`, `http://localhost`, `http://[::1]` với port tùy
chọn; không nhận credential, path tùy ý, dấu `?` hoặc `#` kể cả phần theo sau rỗng.
Timeout phải hữu hạn, dương và áp dụng cho từng thao tác socket, không phải hạn
chót của toàn bộ request/lượt batch. Response tối đa 4 MiB. CLI không có provider `fake`;
test gọi `run_batch`
với `FakeProvider`, HTTP test dùng server giả trong tiến trình và không cần Ollama.
stdout/stderr chỉ có số tổng hợp, nhãn cố định và mã lỗi; không in đường dẫn hay
giá trị trích xuất. Mã thoát 0 khi hoàn tất (kể cả từng file lỗi), 2 khi tham số,
an toàn đường dẫn hoặc I/O của lệnh không hợp lệ. Lỗi ngoài dự kiến chỉ in
`INTERNAL_ERROR`, không traceback hay message exception. Không ghi/xóa trong input.

### Giữ response thô để chẩn đoán offline

`run --keep-raw` và `bench --keep-raw` ghi thêm `<stem>.raw.json` cạnh mỗi
`<stem>.result.json`, kể cả trong warmup và mọi lượt đo của bench. Mặc định tắt;
không có biến môi trường/config key tương ứng, `pull` không nhận cờ này.
File raw được tạo mới, không ghi đè; lỗi input không tạo file raw.

File có dạng `{"calls": [...]}` theo thứ tự gọi provider. Mỗi phần tử gồm
`call`, `num_ctx`, `prompt_version`, `response`, `done_reason`. Nhãn `call` là
`whole`, `header`, `block-N` (N từ 1 theo thứ tự block thực gọi); model dự phòng
dùng `fallback` và thêm `stage` chỉ nhãn gốc. Mỗi lần retry context vẫn giữ một
phần tử riêng; lỗi provider có `response` và `done_reason` là null. Không lưu
prompt, schema hoặc văn bản OCR riêng trong file raw. `compare`, bench,
`draft-gold` và `--only-fallback-candidates` bỏ qua các file `.raw.json`.

**File raw chứa dữ liệu CV do model trả về. Chỉ dùng trên máy chủ dự án trong
thư mục output riêng tư, xóa sau khi chẩn đoán. Không log nội dung response.**

## Gold v2 và so khớp

Gold v2 gồm đúng `schemaVersion: "experience-gold/2"`, `status`, `personal`,
`experiences`. Mỗi công ty chứa danh sách `positions` không rỗng, ví dụ tổng hợp:

```json
{
  "schemaVersion": "experience-gold/2",
  "status": "DRAFT",
  "personal": {"fullName": null, "gender": null, "location": null, "dateOfBirth": null},
  "experiences": [{
    "company": "Acme Synthetic", "companyLocation": null,
    "start": "2018", "end": "2024", "ongoing": false,
    "positions": [
      {"title": "MANAGER", "start": "2020", "end": "2024", "ongoing": false},
      {"title": "EXECUTIVE", "start": "2018", "end": "2020", "ongoing": false}
    ]
  }]
}
```

Các object phải đủ và đúng tập key; giá trị chuỗi có thể null, `ongoing` phải là
boolean. `company` và `title` không được cùng null trong một vị trí. Date kinh
nghiệm nhận `YYYY` hoặc `YYYY-MM` với tháng 01–12; `dateOfBirth` nhận thêm
`YYYY-MM-DD` hợp lệ lịch. `ongoing=true` buộc `end=null`. Gold không có evidence,
contacts, summary hay issue. Sai định dạng trả `INVALID_GOLD`.

Gold v1 không có `schemaVersion` vẫn đọc được: mỗi mục phẳng thành một vị trí,
giữ kiểm tra kiểu dữ liệu cũ để tương thích (kiểm nghiêm ở trên áp dụng cho v2),
gộp các mục **liền nhau** có company khác null và bằng nhau sau NFC, casefold,
gộp/strip khoảng trắng. Giữ thứ tự và chuỗi công ty đầu tiên; company null không
gộp, cùng công ty xuất hiện lại sau công ty khác vẫn là nhóm riêng. Quy tắc này
cũng áp dụng cho draft và kết quả trích xuất phẳng khi so khớp.

`draft-gold` chỉ tạo trạng thái `DRAFT`; con người kiểm tra, sửa và đổi thành
`CONFIRMED`. Nháp luôn là v2, `companyLocation=null`, kỳ công ty có
`start=null`, `end=null`, `ongoing=false` để người duyệt điền khoảng chung nếu CV
có ghi; vị trí giữ date của từng mục. Lệnh cho phép thư mục gold đã có nội dung,
bỏ qua mọi gold đã tồn tại và đếm `skipped_existing`; không ghi đè.
Output vẫn phải ngoài repo, tách khỏi
results. `draft-gold` không biết thư mục OCR input của lần `run` trước: không chọn
output trùng hoặc nằm trong thư mục OCR đó. File result không hợp lệ được đếm
trong `errors`.

`compare` ghép đúng stem, chỉ dùng gold `CONFIRMED`, đếm `skipped_draft`,
`missing_results`, `unpaired_results`, `invalid_gold`, `invalid_results` và
`compared`. `unpaired_results` đếm result không có file gold tương ứng; gold DRAFT
hoặc gold không hợp lệ vẫn là file gold tương ứng. `invalid_gold` đếm file gold
không hợp lệ; `invalid_results` chỉ kiểm/đếm result ghép với gold CONFIRMED hợp lệ.
File lỗi không đóng góp số liệu.
So sánh dùng NFC, casefold và gộp/strip khoảng trắng; null khác chuỗi rỗng.
Personal có `correct`, `wrong`, `missing`, `extra`; hai phía cùng null tính là
`correct`.

Mức **strict** trên giữ nguyên để so lịch sử. Mức **loose** chấm song song bằng
NFC, casefold, gộp khoảng trắng; đổi gạch `‐`, `‑`, `‒`, `–`, `—`, `−` thành `-`,
nháy `‘`, `’`, `‚`, `‛`, `′` thành `'` và `“`, `”`, `„`, `″` thành `"`.
Loose bỏ khoảng trắng quanh `-`, `|`, `/` và bỏ liên tiếp dấu `.,;:` cùng khoảng
trắng ở hai đầu; kết quả rỗng thành null. Không bỏ từ hay so khớp chuỗi con:
gold `Acme Co` và dự đoán `Acme Co, Hanoi` vẫn sai ở cả hai mức.
Grouping và kỳ kinh nghiệm dùng cùng quy tắc ở cả hai mức.

`experiences.<kind>.loose` chứa `matched`, `predicted`, `gold`, `precision`,
`recall`; `personal.<field>.loose` chứa `correct`, `wrong`, `missing`, `extra`.
`compare` và `bench --json` xuất đủ hai mức; bench cộng số đếm loose qua các
lượt đo rồi tính lại tỷ lệ. Bảng bench đặt cột loose ngay cạnh cột strict của
từng cấu hình, mỗi mức có delta riêng. Chỉ số không có mức loose hiển thị `-`
trong cột loose.

Mức **core** thêm `experiences.{companies,titles,positions}.core`, gồm
`matched`, `predicted`, `gold`, `precision`, `recall`. Công ty bỏ phần trong
ngoặc, cắt phần sau ` - `, ` – `, ` — `, `|` hoặc ngoặc mở còn lại, rồi dùng
loose, bỏ từ pháp lý/địa lý (`công ty`, `cty`, `cổ phần`, `tnhh`, `co`, `ltd`,
`jsc`, `corp`, `corporation`, `company`, `companny`, `group`, `vietnam`,
`việt nam`, `viet nam`, `vn`) và giữ chữ/số. Chức danh cắt tại các dấu phân
cách trên trước khi dùng loose và giữ chữ/số. Công ty lõi rỗng bị bỏ; chức
danh lõi rỗng không góp vào titles/positions. Các mục còn lại vẫn dùng multiset,
không gộp thêm công ty theo tên lõi và không tăng matched vì dự đoán trùng.

Positions core so cả `(company, title, start, end, ongoing)` theo kỳ hiệu lực
và độ chính xác tháng hiện có. `experiences.positions.coreYear` chỉ dùng
`(company, title, năm start, năm end)`, giữ null và không đưa ongoing vào key.
`personal.fullName.core` có `correct`, `wrong`, `missing`, `extra`: bỏ ngoặc
và danh xưng `Mr`, `Mrs`, `Ms`, `Miss` (kèm dấu chấm tùy chọn), dùng loose rồi
giữ chữ/số. Các metric này chỉ phục vụ đo lường, không sửa kết quả trích xuất.
Bench cộng số đếm qua các lượt rồi tính lại precision/recall; core/coreYear
in thành dòng riêng và hiển thị `-` ở cột loose.

Kỳ công ty dùng nguyên bộ `(start, end, ongoing)` đã ghi trong gold nếu có start,
end hoặc ongoing; nếu chưa có thì suy từ vị trí: start sớm nhất, end muộn nhất,
ongoing nếu bất kỳ vị trí nào ongoing (khi đó end=null). Kết quả trích xuất luôn
suy kỳ công ty từ vị trí. Khi chọn biên, `YYYY` sớm là `YYYY-01`, muộn là
`YYYY-12`; giữ chuỗi gốc được chọn, không tự thêm tháng. Kỳ hiệu lực vị trí dùng
date riêng khi có start **và** (end hoặc ongoing), còn lại dùng kỳ công ty.
Hai phía áp dụng cùng quy tắc; các key date vẫn so khớp nguyên giá trị đã chọn.

Kinh nghiệm dùng bốn nhóm multiset trong từng CV:

| Nhóm | Key |
| --- | --- |
| `companies` | company |
| `companyPeriods` | (company, start, end, ongoing) của công ty |
| `titles` | (company, title) |
| `positions` | (company, title, kỳ hiệu lực vị trí) |

**`positions` là chỉ số bộ ba dùng cho ngưỡng 90%.** Mỗi nhóm có `matched`,
`predicted`, `gold`, `precision`, `recall`; multiset không cho dự đoán lặp khớp
vượt số lần xuất hiện trong gold. Key thiếu company bị loại; `titles` và
`positions` cần thêm title khác null. `companyPeriods` loại kỳ hoàn toàn chưa
biết `(null, null, false)`. Các key bị loại không đóng góp mẫu số.
`companyLocation` chưa chấm vì kết quả chưa có field này; output ghi
`"companyLocation": "NOT_SCORED"`.

Mẫu số 0 cho tỷ lệ 0. `average_seconds` chỉ tính các CV đã so khớp. Không dùng
thứ tự experience để ghép, không tìm gần đúng hay suy ra danh tính.
Không có `--json` thì in từng chỉ số; có cờ thì in cùng số liệu JSON.

Artifact result/gold chứa giá trị tổng hợp riêng tư của lượt chạy: giữ ngoài Git,
không đưa vào log hoặc artifact công khai. Giữ nguyên OCR đầu vào khi có lỗi.

## Trích xuất mở rộng v3 (E12)

Chọn `CVC_LLM_EXTRACTION=v3` trong cấu hình `run`, `pull` hoặc từng file cấu hình bench;
mặc định `v2` giữ hành vi cũ. V3 yêu cầu đồng thời `CVC_LLM_PROMPT_RULES=v4`,
`CVC_LLM_MODE=whole`, `CVC_LLM_EVIDENCE=quote`, `CVC_LLM_NAME_STYLE=clean`.
Thiếu rules v4 trả `EXTRACTION_V3_REQUIRES_RULES_V4`; sai tổ hợp còn lại trả
`EXTRACTION_V3_REQUIRES_WHOLE_QUOTE_CLEAN`. Với `pull`, v3 cần backend bật config
mapping v2 (engine `llm-extraction/2.0`, schemaVersion 5); v2 giữ engine `llm-extraction/1.0`.
Sản phẩm gửi trong `extended` gắn bằng chỉ số vị trí của cùng body, qua lọc và khử trùng;
vị trí bị bỏ làm sản phẩm bị bỏ kèm `PRODUCT_UNLINKED`.

Hướng dẫn, schema, ví dụ tự bịa và bảng domain nằm ở đầu prompt và giống nhau
giữa các CV; CV đã escape nằm cuối giữa delimiter. OpenAI gửi `prompt_cache_key`
theo phiên bản và hash prefix; Anthropic đánh dấu `cache_control: ephemeral` ở
khối tĩnh. Chỉ v3 có tham số cache; prompt không có delimiter giữ body cũ.
Riêng OpenAI v3 với schema whole, `input` gồm hai message: `developer` chứa phần tĩnh
và `user` chứa CV giữa delimiter, để phần tĩnh kết thúc tại ranh giới message cho cache.
Lời gọi personal/header và blocks fallback vẫn dùng `input` là chuỗi.
API mặc định tối đa 6000 output token cho v3 (v2 giữ 4000); có thể đặt
`CVC_LLM_MAX_OUTPUT_TOKENS`. Giá trị caller truyền rõ (ví dụ normalize: 2000)
được ưu tiên trước mặc định. Bị cắt có issue `OUTPUT_TRUNCATED`.
Khi whole thất bại hoặc chuyển sang blocks, kết quả v3 vẫn có `extended` rỗng;
blocks không gọi thêm LLM để lấy trường mở rộng.

Dùng gold riêng tư theo [gold v3](../docs/llm/gold-v3-spec.md),
`schemaVersion=experience-gold/3`. Mỗi vị trí có `products`; cấp CV có `skills`,
`education`, `languages`, `certificates`. Chuỗi rỗng hoặc chỉ khoảng trắng ở
trường mở rộng tương đương null; bỏ tên rỗng khi chấm. Gold được kiểm tra chính
xác tập khóa, kiểu dữ liệu, ngày, năm chứng chỉ và nhãn domain v0 hoặc
`Khác: <nhãn không rỗng>`. Một thư mục gold v3 tính được toàn bộ metric cũ
(personal, experience, loose, core, coreYear) và metric mới; có thể trộn v2/v3.
Gold v2 không tạo nhóm `extended`.

Chỉ khi có gold v3 `CONFIRMED` ghép được kết quả hợp lệ, compare thêm nhóm
`extended` với `compared`, `missing_extended`, `invalid_extended` và các khóa metric sau:

- `products.name`: tên sản phẩm theo công ty/chức danh, không dùng ngày.
- `products.client`: khóa sản phẩm kèm khách hàng nếu có.
- `products.domain`: khóa sản phẩm kèm nhãn domain, so chính xác NFC + strip,
  phân biệt chữ hoa/thường ở cả hai mức.
- `skills`: tên kỹ năng, bỏ trùng trong từng CV ở từng mức chuẩn hóa.
- `education`: trường + bằng cấp; không chấm ngành/ngày.
- `education.school`: chỉ trường; mức thường dùng `normalize_loose(school)`.
- `languages`: tên ngoại ngữ; không chấm trình độ.
- `certificates.name`: tên chứng chỉ; không chấm nơi cấp/năm.

Mỗi metric có `matched`, `predicted`, `gold`, `precision`, `recall`, `f1` và
nhóm `core` có cùng các số đó. Mức thường dùng `normalize_loose`; mức core
dùng tên lõi công ty/chức danh và tên văn bản bỏ ngoặc, hậu tố theo dấu cắt,
dấu câu. Bộ đếm multiset giữ các mục lặp, chỉ số khớp không vượt gold;
khi so phần tên của cả ba metric sản phẩm ở mức core, bỏ lặp các hậu tố
`project`, `system`, `program`, `implementation`, `software`, `dự án`, `hệ thống`
nếu phần còn lại không rỗng. `education.school.core` cắt tên trường tại
` – `, ` - `, dấu phẩy hoặc ngoặc mở rồi chuẩn hóa như `core_text`.
`education.core` dùng trường lõi và bằng lõi: khớp đủ trường/bằng trước,
sau đó ghép theo trường khi một bên thiếu bằng; mỗi mục chỉ khớp tối đa một lần.
Kỹ năng được bỏ trùng trước khi đếm. Kết quả thiếu khóa `extended` được coi
là dự đoán rỗng và tăng `missing_extended`. Nếu `extended` sai cấu trúc,
tăng `invalid_extended`, coi dự đoán mở rộng rỗng và vẫn chấm toàn bộ metric cũ.

Prompt v3 dùng hậu tố phiên bản `-x3.1`, nhận sản phẩm ứng viên trực tiếp phụ trách,
các tiêu đề kỹ năng tương đương và tách bậc bằng khỏi ngành học. Với whole dùng
quote và `prompt_rules=v4` (v2/v3), nếu ít nhất 3 vị trí và ít nhất một nửa mất
ngày bắt đầu do `QUOTE_NOT_FOUND`, gọi lại cùng prompt/schema/context/timeout
một lần. Chỉ giữ lần gọi lại nếu số vị trí không giảm và số vị trí giữ được ngày
bắt đầu tăng; hòa, ít vị trí hơn, JSON hỏng hoặc lỗi provider giữ lần đầu.
Extended, lỗi và `OUTPUT_TRUNCATED` đi theo lần được chọn.
Issue `DATE_RETRY` chỉ có mã, không có nội dung; số lời gọi tăng nhưng tổng block
không đổi. Personal/header và chế độ lines không áp dụng quy tắc này.

Bench in cùng tên metric đầy đủ, ví dụ `extended.products.name.core.f1`,
`extended.education.recall`, `extended.certificates.name.f1`. Precision,
recall và F1 được tính lại từ tổng đếm của các lần đo, không cộng các tỷ lệ.
Bench giữ `cached_input_tokens.count/.average/.total` và báo `cache_hit_ratio`
theo từng cấu hình. Với Anthropic, mẫu số là tổng `prompt_tokens.total`,
`cached_input_tokens.total`, `cache_write_tokens.total` vì input usage chưa gồm
token cache. Với OpenAI và provider khác, mẫu số là `prompt_tokens.total`
(input usage OpenAI đã gồm cached tokens). Tử số luôn là `cached_input_tokens.total`;
tỷ lệ được giới hạn trong [0, 1]. Không có mẫu cached tokens hoặc mẫu số 0 thì
trả null, bảng in `-`; delta là null nếu một trong hai cấu hình có tỷ lệ null.
Warmup không tính vào số liệu. Usage thiếu do timeout không được suy đoán.
Mọi báo cáo chỉ chứa số tổng hợp, không in giá trị trích xuất.

### Extraction `tf` (TF-08)

`CVC_LLM_EXTRACTION=tf` giữ mọi hành vi của `v3` (cùng điều kiện rules `v4`, mode `whole`,
evidence `quote`, name style `clean`) và thêm khối template: `objective`, `hometown`,
`references`, `referencesOnRequest`, `achievements`, `salary` (schema `whole_schema_tf`, hợp đồng
[remote template](../docs/contracts/llm-remote-template.md)). Prompt có hậu tố `-x4`, bỏ câu
gender "display-only". `validate_tf.validate_whole_tf` giữ giá trị nguyên văn trong quote và ghi
kết quả vào `ExtractionResult.template`; LLM không trả email/phone của người tham chiếu.
Giới hạn mặc định 10 reference và 50 achievement. `pull` với `tf` (TF-09) quảng bá và nhận job
`llm-extraction/3.0` (config backend `schemaVersion: 6`, có khóa `template`); `v3` vẫn nhận `2.0`, mặc định nhận
`1.0`. Body result = body engine 2.0 cộng khóa `template` đúng
[remote template](../docs/contracts/llm-remote-template.md):

- `references` gửi mọi mục đúng cấu trúc (backend tự cắt theo `maxItems`), mỗi mục kèm `span` và evidence từng trường.
  Email/phone nằm trong `span` của một reference (đầu tiên mỗi loại theo thứ tự xuất hiện) được gán cho reference đó và
  không vào `personal`/`other`; span của mọi reference định vị được đều chặn liên hệ, kể cả mục bị bỏ, bị cắt hoặc khi
  `references` bị tắt (span dài hơn 1500 ký tự hoặc giao với tên ứng viên không dùng để chặn, như backend).
- `links` (module `links.py`): regex trên `raw_text` từng trang (`http(s)://`, `www.`, `linkedin.com/`, `github.com/`,
  `facebook.com/`, `behance.net/`) sau khi bỏ dấu câu cuối, cộng annotation `pages[].links` của input; chỉ http(s),
  URL trùng giữ nguồn `TEXT`; tôn trọng `enabled`/`maxItems`. Engine 3.0 không gửi `url` trong `other`.
- Mục `template` bị tắt không gửi dữ liệu. Không log URL, email, số điện thoại hay nội dung CV.
Provider API xử lý `tf` như `v3` (cache prefix, 6000 output token).

## Cấu hình `run`

Sao chép `.env.example` thành `llm-worker/.env` (mẫu dùng OpenAI `gpt-6-luna`, effort `low`,
extraction `tf`), rồi điền `OPENAI_API_KEY` và kiểm `CVC_LLM_MODEL`. Ví dụ `run` ở trên dùng provider/model từ file này.
Provider và model bắt buộc phải được đặt; không có model mặc định.
Bộ đọc chỉ dùng thư viện chuẩn, không thay đổi `os.environ`.

Mỗi khóa lấy giá trị theo thứ tự **CLI > biến môi trường > file `.env` > mặc định**.
Giá trị rỗng hoặc chỉ khoảng trắng được coi là chưa đặt. File mặc định được tìm
từ vị trí package, không phụ thuộc thư mục làm việc. Có thể chọn file khác bằng
`run --env-file PATH`. File mặc định không tồn tại được bỏ qua; file chọn tường minh
không tồn tại trả `ENV_FILE_NOT_FOUND`.

| Biến | Tham số CLI | Mặc định / giới hạn |
| --- | --- | --- |
| `CVC_LLM_PROVIDER` | `--provider` | Bắt buộc; `ollama`, hoặc `openai`/`anthropic` khi `CVC_LLM_ALLOW_API=true` |
| `CVC_LLM_MODEL` | `--model` | Bắt buộc, tag model đã chuẩn bị |
| `CVC_LLM_BASE_URL` | `--base-url` | `http://127.0.0.1:11434`, chỉ HTTP loopback như trên |
| `CVC_LLM_TIMEOUT_S` | `--timeout` | 120, số hữu hạn lớn hơn 0 |
| `CVC_LLM_MODE` | `--mode` | `blocks`; chỉ nhận `blocks` hoặc `whole` |
| `CVC_LLM_EXTRACTION` | — | `v2` mặc định; `v3` yêu cầu rules `v4`, mode `whole`, evidence `quote`, name style `clean`; pull v3 cần backend bật config mapping v2 (engine `llm-extraction/2.0`) |
| `CVC_LLM_WHOLE_TIMEOUT_S` | `--whole-timeout` | 900, số hữu hạn lớn hơn 0; chỉ dùng cho whole |
| `CVC_LLM_MAX_BLOCKS` | `--max-blocks` | 20, số nguyên từ 0 |
| `CVC_LLM_TEMPERATURE` | `--temperature` | 0, số hữu hạn từ 0 đến 2 |
| `CVC_LLM_THINK` | `--think {true,false}` | false; file/môi trường không phân biệt hoa thường |
| `CVC_LLM_NUM_CTX` | `--num-ctx` | 8192; số nguyên từ 1 đến 1048576 |

Với VRAM 4 GB, context mặc định 8192 có thể tràn sang CPU; giảm
`CVC_LLM_NUM_CTX` nếu xử lý chậm.

V3 nối schema và validation mở rộng vào pipeline `whole`; `prompt_version`
thêm hậu tố `-x3` sau `-r4`. Chi tiết ở mục “Trích xuất mở rộng v3 (E12)” phía trên.

File `.env` phải là UTF-8 strict, tối đa 64 KiB. Dòng trống và dòng bắt đầu bằng
`#` được bỏ qua; dòng còn lại có dạng `KEY=VALUE`, bỏ khoảng trắng ở hai đầu.
Value có thể được bao bởi một cặp nháy đơn hoặc kép; không nội suy biến hay xử lý
escape/comment cuối dòng. Khóa không thuộc `CVC_LLM_*` được bỏ qua sau khi kiểm
cú pháp; khóa `CVC_LLM_*` không biết hoặc lặp bị từ chối để tránh cấu hình mơ hồ.
File sai cú pháp, UTF-8, kích thước hoặc không đọc được trả `INVALID_ENV_FILE`.
File vẫn được kiểm tra khi CLI đã cung cấp đủ giá trị. `.env` được Git bỏ qua;
chỉ `.env.example` được track, không ghi bí mật hoặc nội dung CV vào cấu hình.

Thiếu provider/model trả `MISSING_CONFIG`; provider không hợp lệ trả
`INVALID_PROVIDER`. Giá trị sai trả mã tương ứng `INVALID_TIMEOUT`,
`INVALID_MAX_BLOCKS`, `INVALID_TEMPERATURE`, `INVALID_THINK`, `INVALID_NUM_CTX`.
Mode và timeout whole sai trả `INVALID_MODE`, `INVALID_WHOLE_TIMEOUT` tương ứng.
Base URL không hợp lệ trả `OLLAMA_HOST_NOT_LOCAL`. Sai cú pháp CLI (kể cả
`--think` ngoài hai lựa chọn) trả `INVALID_ARGUMENTS`. Lỗi chỉ in mã cố định,
không in giá trị, tên khóa lạ, nội dung file hay đường dẫn; mã thoát là 2.
`draft-gold` và `compare` không đọc cấu hình này.

## E5 — Trích xuất toàn CV bằng mode whole

Mặc định vẫn là `blocks`. Bật `run --mode whole` hoặc đặt `CVC_LLM_MODE=whole`
trong môi trường tiến trình/`.env`; ưu tiên CLI > môi trường > `.env`. `pull`
chọn mode qua cấu hình môi trường/`.env`. Whole gửi toàn bộ text các trang `ok`
trong một lời gọi với schema gộp `{personal, experiences}` để lấy các vị trí công việc
ngoài heading kinh nghiệm. Prompt và schema của lời gọi whole giữ nguyên bản cũ;
pipeline bỏ giá trị và issue personal của lời gọi đó rồi gọi personal riêng trên header.
Contacts regex, kiểm evidence/ngày và khử kinh nghiệm trùng vẫn dùng quy tắc chung.
Evidence luôn thuộc một trang; whole thông thường báo tiến độ `1/2`, `2/2` và
không dùng `max_blocks`. Lời gọi personal dùng context/timeout thông thường.

Context được chọn tự động từ 8192, 16384, 24576, 32768 theo
`ceil(len(prompt) / 2.5) + 4096`, thay cho `CVC_LLM_NUM_CTX` ở lời gọi whole.
Timeout whole mặc định 900 giây, đổi bằng `--whole-timeout` hoặc
`CVC_LLM_WHOLE_TIMEOUT_S`; timeout này cũng áp dụng cho từng thao tác socket.
Nếu ước lượng vượt 32768, CV đó dùng lại `blocks` với context/timeout/giới hạn block
thông thường; issue nội bộ `WHOLE_TOO_LONG` được đếm trong `run-summary.json`
(`whole_fallbacks` là số CV fallback). Pull ghi `mode=whole fallback=blocks`
trong `extraction_done` và không gửi issue này cho backend.

`prompt_version` của kết quả/batch whole và `provenance.promptVersion` lúc claim
của pull whole luôn là `llm-extraction-prompt/whole-2`, kể cả CV fallback blocks,
để provenance lúc submit khớp claim. Mode blocks dùng `llm-extraction-prompt/3`.
Log `worker_start` và `extraction_done` ghi mode, không chứa nội dung CV.

Với VRAM 4 GB, các bậc 16k/24k có thể đẩy một phần xử lý sang CPU, làm tăng thời
gian chạy. Người dùng có thể tự đặt `OLLAMA_FLASH_ATTENTION=1` và
`OLLAMA_KV_CACHE_TYPE=q8_0` cho tiến trình Ollama; worker không đặt các biến này.
Whole ưu tiên độ đầy đủ; đo trên cùng bộ OCR tổng hợp và cùng gold đã xác nhận:

```powershell
py -3.14 -m cv_compass_llm run --input C:\cv-compass-synthetic\ocr --output C:\cv-compass-synthetic\run-blocks --mode blocks
py -3.14 -m cv_compass_llm run --input C:\cv-compass-synthetic\ocr --output C:\cv-compass-synthetic\run-whole --mode whole --whole-timeout 900
py -3.14 -m cv_compass_llm compare --results C:\cv-compass-synthetic\run-blocks --gold C:\cv-compass-synthetic\gold --json
py -3.14 -m cv_compass_llm compare --results C:\cv-compass-synthetic\run-whole --gold C:\cv-compass-synthetic\gold --json
```

So sánh metric từ `compare` cùng `total_seconds`, `average_seconds` và
`whole_fallbacks` trong summary; mỗi lượt cần thư mục output mới hoặc rỗng ngoài repo.

### E8 — Personal và summary

Cả hai mode chọn trang có dấu hiệu personal trong ba trang `ok` đầu tiên (E6),
mặc định trang `ok` đầu tiên, rồi thêm trang liền kế nếu trang đó có text `ok`.
Header tối đa 8000 ký tự kể cả dấu xuống dòng nối trang; offset vẫn tính theo
code point của từng trang nguồn.

Schema personal riêng nhận summary là `null` hoặc danh sách 1–8 đoạn
`{quoteStart, quoteEnd}`. Model chép khoảng 5–12 từ đầu/cuối mỗi đoạn Summary,
Profile, Career Objective, Tóm tắt, Định hướng nghề nghiệp hoặc Mục tiêu nghề nghiệp.
Validator lấy nguyên văn giữa hai mốc, nối các phần theo thứ tự đọc bằng `\n`,
tổng tối đa 6000 ký tự. Đoạn vắt trang tách thành evidence cho từng trang;
toàn summary tối đa 8 evidence, tăng theo `(page, start)` và không chồng nhau.
Mốc thiếu, ngược, chồng lấn hoặc kết quả quá dài bị bỏ kèm `QUOTE_NOT_FOUND.summary`.

Matcher chỉ dành cho personal chịu khác biệt nháy cong/thẳng, gạch `–—‐`/`-`,
khoảng trắng quanh dấu câu và NFD/NFC, giữ offset và giá trị nguyên văn nguồn.
Không sửa chữ/số hay bỏ dấu. Phone nhận cả ký tự OCR rời, dấu chấm và mã `(+84)`;
loại chuỗi ngày/năm, giữ nguyên văn số điện thoại. Số bắt đầu bằng `0` nhận 9–10 chữ số sau số 0
(di động và máy bàn như `028 3822 1234`).

`FieldValue.evidence` giữ phần đầu; `additional_evidence` chứa các phần tiếp theo
của summary, rỗng với field thông thường. Payload compact gửi summary evidence
là object khi một phần, mảng khi nhiều phần, theo contract E9.

## L5 — Worker kéo việc từ backend

Lệnh `pull` nhận từng job qua `/internal/mapping/v1`, tải OCR vào bộ nhớ, dùng
provider L1 đã cấu hình và gửi kết quả bản gọn `cv-compass.llm-mapping/1.0`.
Không truy cập DB, không ghi CV/prompt/output ra đĩa. Heartbeat chạy trong thread
riêng theo khoảng thời gian backend trả; trích xuất chạy ở thread chính.

Thiết lập `CVC_LLM_PROVIDER`, `CVC_LLM_MODEL` và các tùy chọn Ollama như L1b trong
`llm-worker/.env`. Thêm `CVC_LLM_BACKEND_URL` (chỉ origin, không dấu `/` cuối):
HTTP chỉ cho `127.0.0.1`, `localhost`, `[::1]`; máy khác bắt buộc HTTPS.
Không dùng proxy hệ thống và không theo redirect, kể cả redirect cùng host.

Token do chủ dự án cấp, chỉ truyền qua **biến môi trường tiến trình**
`CVC_LLM_WORKER_TOKEN`, gồm 43–256 ký tự `A-Z a-z 0-9 _ -`. Không có flag CLI
nhận token. Có key token trong `.env` là lỗi `TOKEN_IN_ENV_FILE`, kể cả khi môi
trường đã có token hợp lệ. Không commit `.env`; `.env.example` chỉ có giá trị giả.
Không ghi token thật vào lịch sử lệnh, log hay tài liệu.

Sau khi token đã được cấp vào môi trường tiến trình, chạy tại `llm-worker/`:

```powershell
$env:PYTHONPATH='src'
py -3.14 -m cv_compass_llm pull
# Xử lý tối đa một attempt (204 thì thoát thành công):
py -3.14 -m cv_compass_llm pull --once
# Chọn file cấu hình khác, cùng quy tắc parser L1:
py -3.14 -m cv_compass_llm pull --env-file .env --once
```

| Biến bổ sung | Mặc định | Giới hạn |
| --- | --- | --- |
| `CVC_LLM_BACKEND_URL` | bắt buộc | origin HTTPS hoặc HTTP loopback |
| `CVC_LLM_WORKER_TOKEN` | bắt buộc | chỉ môi trường tiến trình |
| `CVC_LLM_WORKER_VERSION` | `dev` | `[A-Za-z0-9._:/@+-]{1,128}` |
| `CVC_LLM_POLL_S` | `5` | số nguyên 1–300 |
| `CVC_LLM_HTTP_TIMEOUT_S` | `10` | số nguyên 1–120 |
| `CVC_LLM_MAX_HTTP_ATTEMPTS` | `3` | số nguyên 1–10 |
| `CVC_LLM_LOG_LEVEL` | `INFO` | `DEBUG`, `INFO`, `WARNING`, `ERROR` |

Model phải thỏa cùng regex provenance như worker version. Cấu hình vẫn ưu tiên
môi trường trên `.env`; `--log-level` ưu tiên trên môi trường và `.env`.
Giá trị mức log sai trả `CVC_LLM_LOG_LEVEL INVALID_LOG_LEVEL`, không in giá trị.

Mỗi request retry tối đa theo cấu hình, chỉ khi lỗi mạng/timeout/503, backoff
1, 2, 4 rồi tối đa 8 giây. Claim retry giữ nguyên body, Idempotency-Key và lease
token, kể cả khi poll tiếp sau một đợt retry chưa rõ kết quả. Result/failure
retry giữ nguyên byte; không đổi sang failure sau khi đã bắt đầu gửi result.
204 được poll lại bình thường; 503/lỗi mạng đã hết lượt retry thì chờ `POLL_S`.
Với `--once`, claim hết lượt retry thì thoát 2.

Heartbeat được gửi sau tối đa nửa TTL lease còn lại hoặc một heartbeat interval,
tùy khoảng nào ngắn hơn, để gia hạn cả lease ngắn hơn interval đã khai báo.
Heartbeat mất fencing/xác thực hoặc hết lượt retry thì bỏ outcome để backend
thu hồi lease. Worker không gửi outcome sau thời hạn lease đã biết. Khi còn
một khoảng heartbeat đến hạn chót, supervisor gửi `PROVIDER_TIMEOUT` nếu còn
lease và bỏ kết quả trả về muộn. Provider đang chạy có thể chỉ trả quyền điều
khiển khi hết timeout riêng của nó; worker đợi trước khi claim job tiếp theo.
Ctrl+C gửi `WORKER_SHUTDOWN` best effort nếu chưa gửi outcome, rồi thoát 130.

Kết quả có đúng 7 key personal; email/phone đầu tiên theo page/offset vào
personal, phần còn lại và URL vào `other`. Field tắt là null, experiences tắt
là `[]`, `other` tắt là `[]`; vượt `maxItems` thì giữ thứ tự và thêm
`OTHER_TRUNCATED`. Không cắt kết quả vượt 1 MiB. Issue của L1 dùng field con
kinh nghiệm được đổi thành `experiences`; chỉ mã issue do worker sở hữu được gửi.
Email/phone tắt cũng bị loại khỏi `other`. Evidence của field chuỗi, kể cả summary một phần, được thu hẹp
về đúng lát cắt của value trong quote, so theo Unicode whitespace của backend,
giữ offset code point và nguyên văn nguồn. Summary nhiều phần giữ từng evidence nguồn,
kiểm giá trị bằng các text nối theo thứ tự sau chuẩn hóa khoảng trắng; mọi summary
vẫn tối đa 6000 ký tự. Không tìm được thì bỏ field kèm
`QUOTE_NOT_FOUND`; gender, dateOfBirth và period giữ quote gốc. Ngày ngoài giới
hạn verifier hoặc period sai thứ tự/ongoing có end bị bỏ kèm `INVALID_DATE`;
period lỗi được xóa đồng thời start/end/ongoing và evidence period.
Payload nhận DOB `YYYY`, `YYYY-MM` hoặc `YYYY-MM-DD` hợp lệ lịch, năm 1900–2100;
period chỉ nhận `YYYY` hoặc `YYYY-MM`, năm 1950–2100. Parser nhận tháng tiếng Anh
nối năm bằng khoảng trắng hoặc `-`, `–`, `—` (ví dụ `Jan -2019`), và DOB có ngày
như `July 28th,1982`/`28th July 1982` mà không gắn `DOB_DAY_FIRST_ASSUMED`.
Parser DOB hiện chỉ nhận năm 1950–2100 theo giới hạn có sẵn trong `_parts`;
payload chấp nhận năm 1900–2100 như mô tả ở trên.

Stdout chỉ có số đếm `claimed=… accepted=… failed=…` và mã lỗi cố định kèm số
đếm; không có body, đường dẫn, token hoặc thông tin ứng viên. Mã lỗi backend
ngoài tập contract đã biết được báo chung `BACKEND_HTTP_ERROR` để tránh phản
chiếu dữ liệu tùy ý. Lỗi cấu hình chỉ nêu tên biến và mã cố định.

Test L5 dùng `ThreadingHTTPServer` loopback và provider giả trong tiến trình,
chạy cùng lệnh unittest ở trên; không cần backend/Ollama/CV thật.

### Log tiến trình và kiểm tra kết nối

`pull` ghi từng sự kiện qua `logging` ra stderr, flush mỗi dòng, giờ local không
mili giây: `YYYY-MM-DD HH:MM:SS INFO event=claimed attempt=a0000000 engine=llm-extraction/1.0`.
Các sự kiện gồm `worker_start`, `waiting`, `claimed`, `input_fetched`,
`extraction_block`, `extraction_done`, `submitting`, `accepted`, `failed`,
`heartbeat_lost`, `backend_error`, `provider_error`, `stopped`; `heartbeat` chỉ ở DEBUG.
`waiting` xuất hiện khi hết việc, 503 hoặc không kết nối được backend, tối đa một
lần mỗi 60 giây cho cùng mã trong đợt chờ. Khi backend trả lời thành công, bộ đếm
thời gian lỗi kết nối được reset; các poll hết việc liên tiếp vẫn không lặp log.
Tiến độ block tính cả lời gọi personal và các block kinh nghiệm thực
sự xử lý (sau giới hạn `max_blocks`); chỉ số bắt đầu từ 1.
Log chỉ có metadata: attempt rút còn 8 ký tự, số trang/ký tự, thời gian, tổng issue
theo mã và field cố định (ví dụ `issues=INVALID_DATE.start:1,QUOTE_NOT_FOUND.title:2`;
field null chỉ ghi mã, `issues=NONE:0` khi không có issue). Allowlist mã giữ nguyên.
Model dạng URL/đường dẫn
tuyệt đối được che bằng `REDACTED`. Origin chỉ hiện host:port; không ghi OCR, prompt, output, evidence,
giá trị ứng viên, token/hash, URL đầy đủ, đường dẫn hay message exception.
Logger riêng chỉ được cấu hình trong lúc chạy lệnh; stdout bộ đếm giữ nguyên.

```powershell
py -3.14 -m cv_compass_llm pull --log-level DEBUG
py -3.14 -m cv_compass_llm check --env-file .env
```

`check` chỉ đọc: kiểm cấu hình pull (token bắt buộc trong môi trường tiến trình),
gửi `GET /internal/mapping/v1/check` tới backend và `GET /api/tags` tới Ollama.
Với API đã bật cờ, không dựng Ollama: sau `OK config` và kiểm backend, gửi đúng
một `GET https://api.openai.com/v1/models` (Bearer) hoặc
`GET https://api.anthropic.com/v1/models` (`x-api-key`, `anthropic-version=2023-06-01`).
Probe không gửi CV/prompt, không retry, không theo redirect/proxy; giới hạn response 4 MiB.
Chỉ HTTP 200 in `OK api <provider>`; còn lại `FAIL api <provider> code=API_HTTP_<status>`,
`API_UNREACHABLE` hoặc `API_RESPONSE_TOO_LARGE`. Không in body/header/key;
luôn bỏ kiểm model cho API và in `SKIP model`.
Không claim, tải input, gia hạn lease, gửi result/failure hay gọi model.
Filter `MappingWorkerAuthenticationFilter` và provider L4 chỉ kiểm cấu hình/token,
không ghi DB; security chain áp dụng cho toàn `/internal/mapping/**`.
Controller không khai báo route `check`. Chỉ 404 kèm envelope lỗi CV Compass hợp
lệ với `code=NOT_FOUND` được coi là token được chấp nhận. Tương tự, chỉ 401 kèm
`UNAUTHORIZED` được báo token không hợp lệ; 503 kèm `MAPPING_REMOTE_UNAVAILABLE`
và 403 kèm `TLS_REQUIRED` giữ mã cố định đó. 401 kèm `AUTH_REQUIRED`, body không
đúng envelope, hoặc cặp status/code khác trả `BACKEND_PROBE_REJECTED`, không kết
luận token đúng/sai (redirect là `BACKEND_REDIRECT`).
Không theo redirect/proxy; response backend giới hạn 64 KiB, Ollama 4 MiB và
timeout theo từng cấu hình.
Tên model phải trùng chính xác trong tags; cấu hình không có tag chấp nhận thêm
`:latest`. Không in danh sách model hoặc response.

Mỗi dòng stdout là `OK <tên>` hoặc `FAIL <tên> code=<MÃ>`; backend/Ollama chỉ
hiện host:port, model chỉ ghi tên check `model`. Thoát 0 khi mọi check OK, 2 khi
có lỗi. Lỗi kết nối là `BACKEND_UNREACHABLE`/`OLLAMA_UNREACHABLE`, model thiếu là
`MODEL_NOT_FOUND`, token thiếu là `FAIL config code=MISSING_CONFIG`.

## So sánh cấu hình offline (O3)

Lệnh `bench` chạy lần lượt nhiều cấu hình trên cùng thư mục OCR và gold đã xác
nhận, dùng nguyên pipeline của `run` và cách chấm của `compare`. Không cần
backend; model vẫn được gọi qua Ollama local như `run`. Mỗi cấu hình tạo một
`LlmConfig` riêng; mỗi luồng có provider riêng, dùng lại cho warmup và các lượt đo.

```powershell
$env:PYTHONPATH='src'
py -3.14 -m cv_compass_llm bench --input C:\cv-compass-synthetic\ocr --gold C:\cv-compass-synthetic\gold --output C:\cv-compass-synthetic\bench-01 --config base=C:\cv-compass-synthetic\base.env --config candidate=C:\cv-compass-synthetic\candidate.env --repeat 2 --warmup 1
# Thêm --json để lấy cùng số liệu và chênh lệch ở dạng JSON.
```

Mỗi `--config NAME=ENV_FILE` nhận tên `[A-Za-z0-9_-]{1,32}`. Tên trùng, kể cả
khác hoa/thường để tránh chung thư mục trên Windows, trả `BENCH_DUPLICATE_CONFIG`;
tên hoặc cú pháp sai trả `BENCH_INVALID_CONFIG`. File cấu hình chỉ cho phép:
`CVC_LLM_PROVIDER`, `CVC_LLM_MODEL`, `CVC_LLM_BASE_URL`, `CVC_LLM_TIMEOUT_S`,
`CVC_LLM_MODE`, `CVC_LLM_EVIDENCE`, `CVC_LLM_WHOLE_TIMEOUT_S`, `CVC_LLM_MAX_BLOCKS`,
`CVC_LLM_TEMPERATURE`, `CVC_LLM_THINK`, `CVC_LLM_NUM_CTX`, sáu key O4 và ba key O6 bên dưới. Allowlist dễ mở rộng
nằm ở `config.BENCH_ENV_KEYS`. Key khác, kể cả key ngoài tiền tố `CVC_LLM_`,
trả `BENCH_INVALID_CONFIG_KEY`; không in key hoặc giá trị. File vẫn dùng quy tắc
cú pháp/giới hạn kích thước của `.env`. Key trích xuất có giá trị trong file ghi
đè môi trường tiến trình; key thiếu/rỗng lấy từ môi trường rồi tới mặc định.
Bench không đọc `.env` mặc định và không thay đổi môi trường tiến trình.

`--repeat N` mặc định 1, phải từ 1 trở lên (`BENCH_INVALID_REPEAT`);
`--warmup N` mặc định 0, phải không âm (`BENCH_INVALID_WARMUP`). Warmup chạy
một lần trên N file OCR đầu theo thứ tự tên, tối đa số file hiện có, ghi riêng
vào `OUT_DIR/<NAME>/warmup/`. Các lượt đo chạy lại toàn bộ OCR, ghi vào
`OUT_DIR/<NAME>/r1/`, `r2/`, … với result/error và `run-summary.json` như `run`.
Output phải mới hoặc rỗng, ngoài repo, OCR và gold; không ghi đè dữ liệu cũ.
Giữ output riêng tư vì các file result chứa kết quả trích xuất.

`--parallel N` mặc định 1, nhận số nguyên 1–16 (`BENCH_INVALID_PARALLEL`).
Mỗi cấu hình chạy N luồng lấy CV từ một hàng đợi, mỗi luồng giữ provider riêng
để số đo `last_metrics` không tranh chấp. Mỗi CV vẫn có file kết quả riêng;
tổng hợp, ghép gold và so độ ổn định không phụ thuộc thứ tự hoàn thành.
`--parallel 1` giữ cách chạy tuần tự O3. Warmup vẫn chọn N file theo
`--warmup`, không nhân số file theo số luồng.

Bảng có cột cho từng tên cấu hình và cột `Δ` bằng cấu hình đó trừ cấu hình đầu.
JSON có `configurations`, mỗi phần tử gồm `name`, `metrics`, `delta`; tên metric
giống các hàng trong bảng. Báo cáo chỉ in tên cấu hình, tên metric/mã issue và
số; không in tên file CV, đường dẫn, giá trị ứng viên, prompt hoặc output model.

- `experiences.<kind>.precision/recall` cho `positions`, `companies`, `titles`,
  `companyPeriods`; personal theo field được `compare` chấm có
  `correct/wrong/missing/extra`. Các bộ đếm cộng tất cả lượt đo; precision/recall
  tính lại từ tổng matched/predicted/gold. Gold DRAFT không được chấm; bộ đếm
  gold/result lỗi, thiếu hoặc không ghép được cũng xuất hiện trong bảng.
- `seconds.average/p50/p90` đo trên các result thành công của tất cả lượt đo,
  bỏ toàn bộ warmup. p90 nội suy tuyến tính tại `(n-1)*0.9` như E11.
  `seconds.count` cho biết số mẫu; lỗi đọc OCR nằm ở `errors.<code>`.
- `throughput_cv_per_min` = tổng `ok` × 60 / tổng thời gian wall-clock của
  các batch đo, gồm đọc/ghi và gọi model; loại warmup và thời gian chấm gold.
  Không lấy tổng thời gian từng CV làm mẫu số khi chúng chạy song song.
- `prompt_tokens.average`, `output_tokens.average`, `tok_s.average` là TB mỗi
  lời gọi, gộp theo số mẫu metrics E11 của các lượt đo. Mỗi metric có `.count`;
  thiếu metrics không được tính như 0. `tok_s` là tốc độ sinh token như E11.
  Thiếu mẫu hiển thị `-` trong bảng, `null` trong JSON và delta.
- `issues.<code>` cộng issue theo mã; mã không xuất hiện ở một cấu hình có
  số đếm 0 để so delta. `different_cvs` đếm số CV có result/error khác lượt đầu
  ở ít nhất một lượt sau, mỗi CV chỉ tính một lần. So sánh bỏ `seconds` và
  metrics, giữ giá trị, evidence và issue. Dùng temperature 0 để kiểm tra độ
  ổn định; bench không ép lại temperature đã cấu hình.

Test tổng hợp trong `tests/test_bench.py` tiêm `cli.create_provider` hoặc
`run_bench(..., provider_factory=...)` để dùng FakeProvider, không cần Ollama.

## Chạy nhiều worker song song (O7)

Trên tiến trình phục vụ Ollama, đặt `OLLAMA_NUM_PARALLEL` bằng số luồng cần
phục vụ rồi khởi động lại Ollama theo cách đang vận hành. Ví dụ hai luồng:

```powershell
$env:OLLAMA_NUM_PARALLEL='2'
ollama serve
```

VRAM phải đủ cho model và KV cache của mọi luồng; KV cache nhân theo số luồng.
Model 4b với hai luồng context 16k thường không vừa GPU 4 GB. Dùng context
nhỏ hơn hoặc model nhỏ hơn, rồi đo lại; tăng song song không đảm bảo nhanh hơn.

Mở N terminal worker, dùng cùng cấu hình backend/model và cơ chế token hiện
có; đặt tên khác nhau cho từng tiến trình. Ví dụ trong terminal thứ nhất:

```powershell
$env:PYTHONPATH='src'
$env:CVC_LLM_WORKER_NAME='local-1'
py -3.14 -m cv_compass_llm pull
```

Terminal thứ hai dùng `CVC_LLM_WORKER_NAME=local-2` rồi chạy cùng lệnh `pull`.
Tên cấu hình phải khớp `[A-Za-z0-9][A-Za-z0-9-]{0,39}`; sai trả
`CVC_LLM_WORKER_NAME INVALID_WORKER_NAME`, không in giá trị. Có thể đặt trong
`.env`; môi trường tiến trình có ưu tiên cao hơn. Nếu không đặt, tên mặc định
là hostname ngắn đã bỏ ký tự ngoài chữ/số/`-`, nối `-<pid>`, tối đa 40 ký tự
và giữ phần PID. Hostname rỗng sau khi lọc dùng `worker`.

Mọi dòng log `pull` có `worker=<tên>` ngay sau `event=<tên sự kiện>`, kể cả
`worker_start`, heartbeat và lỗi. Tên chỉ dùng trong log local, không gửi lên
backend. Backend vẫn claim bằng khóa hiện có `FOR UPDATE SKIP LOCKED`;
lease 120 giây và heartbeat giữ nguyên. Các lệnh khác không đặt ngữ cảnh worker.

Đo offline trên dữ liệu đã duyệt, output riêng tư ngoài repo:

```powershell
py -3.14 -m cv_compass_llm bench --input C:\cv-compass-synthetic\ocr --gold C:\cv-compass-synthetic\gold --output C:\cv-compass-synthetic\bench-parallel-2 --config base=C:\cv-compass-synthetic\base.env --parallel 2 --repeat 2 --warmup 2
py -3.14 -m cv_compass_llm lifecycle-report --backend-log backend.log --ocr-log ocr.log --llm-log llm.log
```

So sánh `throughput_cv_per_min`, thời gian và chất lượng với lượt `--parallel 1`
trên cùng bộ dữ liệu/cấu hình. Đo end-to-end bằng `lifecycle-report` theo E11
bên dưới: ghép log các tiến trình pull trong cùng cửa sổ đo thành `llm.log`,
giữ timestamp và đồng bộ đồng hồ/múi giờ. Parser tiếp tục nhận dòng có `worker=`.

## Tối ưu tùy chọn sau cờ (O4)

Mặc định mọi tối ưu O4 đều tắt: prompt, schema, request Ollama và version giữ
nguyên như trước O4. Hai cờ giữ nội dung cũ có mặc định `true`; đặt `false` mới
bật tối ưu tương ứng. Cấu hình ưu tiên CLI > môi trường tiến trình > `.env`;
giá trị trống tiếp tục lấy nguồn ưu tiên thấp hơn như các key hiện có.

| Biến | Mặc định | CLI cho `run` và `pull` | Giá trị |
| --- | --- | --- | --- |
| `CVC_LLM_PROMPT_SCHEMA_TEXT` | `true` | `--prompt-schema-text` | `true`/`false` |
| `CVC_LLM_WHOLE_PERSONAL` | `true` | `--whole-personal` | `true`/`false` |
| `CVC_LLM_MAX_OUTPUT_TOKENS` | trống | `--max-output-tokens` | số nguyên dương |
| `CVC_LLM_KEEP_ALIVE` | trống | `--keep-alive` | `[0-9]{1,6}(ms|s|m|h)` hoặc số nguyên `-1`, `[0-9]{1,6}` |
| `CVC_LLM_CTX_CHARS_PER_TOKEN` | `2.5` | `--ctx-chars-per-token` | số hữu hạn từ 0.5 đến 10 |
| `CVC_LLM_CTX_FINE_TIERS` | `false` | `--ctx-fine-tiers` | `true`/`false` |

`PROMPT_SCHEMA_TEXT=false` dùng `Return only JSON.`, bỏ JSON schema trong prompt
và câu tiếng Việt trùng nghĩa, giữ bản tiếng Anh. Schema vẫn được gửi trong
`format` của Ollama. `WHOLE_PERSONAL=false` chỉ yêu cầu `experiences` ở lời gọi
whole; personal vẫn lấy từ lời gọi header riêng. Chỉ hai cờ này đổi version:
`llm-extraction-prompt/3-lean`, `llm-extraction-prompt/whole-2-xp` hoặc
`llm-extraction-prompt/whole-2-lean-xp`. Cờ whole không đổi version ở mode blocks.
Fallback sang blocks vẫn giữ version của mode whole đã yêu cầu.

`MAX_OUTPUT_TOKENS` gửi `options.num_predict`; `KEEP_ALIVE` gửi `keep_alive` ở
gốc request: duration có đơn vị giữ dạng chuỗi; số nguyên không đơn vị gửi dạng
số JSON (giây). Phần chữ số có tối đa 6 chữ số. Trống thì không gửi key.
`-1` giữ model được nạp, `0` yêu cầu dỡ model sau lời gọi. Hệ số context áp cho
whole: `ceil(len(prompt) / CTX_CHARS_PER_TOKEN) + 4096`, chọn bậc nhỏ nhất đủ
trong `8192, 16384, 24576, 32768`; cờ fine thêm `12288`. Vượt bậc cuối vẫn
fallback như trước. Các tùy chọn runtime này không đổi prompt version.

`pull` chốt provenance một lần khi khởi động, dùng chung cho claim và submit;
thay đổi môi trường hoặc `.env` cần khởi động lại tiến trình. `worker_start`
ghi cờ và số: hai cờ prompt/schema, giới hạn output (0 khi không đặt), cờ có
keep-alive, hệ số context, cờ fine và num_ctx (0 khi không đặt).
Giá trị sai trả mã cố định `INVALID_<TÊN_CỜ>`; `pull` thêm tên key môi trường,
không in giá trị đã nhập.

Khi Ollama trả `done_reason=length`, kết quả thêm issue nội bộ
`OUTPUT_TRUNCATED` với field `personal` hoặc `experiences` theo lời gọi.
Issue xuất hiện trong log tổng số và `run-summary.json`; không gửi trong
payload backend. JSON bị cắt vẫn có `LLM_INVALID_JSON` và xử lý lỗi như trước.

`bench --config NAME=ENV_FILE` nhận cả sáu key trên qua `config.BENCH_ENV_KEYS`;
cùng cấu hình được giữ cho warmup và mọi lượt đo. Chỉ đổi mặc định sau khi đo
bằng bench trên bộ dữ liệu đã duyệt. Các test khóa hash hiện có giữ nguyên;
O4 bổ sung hash prompt personal và request whole mặc định bằng fixture tổng hợp.

## Evidence theo số dòng (O5, hợp đồng lines-2 của O10)

`CVC_LLM_EVIDENCE=quote|lines` có mặc định `quote`: giữ nguyên prompt, schema,
request Ollama và định dạng payload backend hiện có, kể cả các tùy chọn O4.
Giá trị sai trả mã cố định `INVALID_EVIDENCE`; `pull` thêm tên key
`CVC_LLM_EVIDENCE`, không in giá trị. Cấu hình dùng thứ tự ưu tiên CLI mapping
> môi trường tiến trình > `.env`; `bench --config` nhận key này trong allowlist.
Hiện parser CLI chưa có `--evidence`; dùng môi trường hoặc `.env` cho `run`/`pull`.

Ở `lines`, mỗi dòng không rỗng của trang OCR `ok` được đánh số toàn tài liệu
`[L<n>]`, có mốc `=== page <p> ===`. Block và header dùng lại số toàn cục,
chỉ gửi các dòng thuộc phạm vi của lời gọi; dòng bị cắt ở giới hạn header bị
bỏ qua. Raw text và offset gốc được giữ nguyên. Hợp đồng `lines-2` thay thế
`lines-1`: model trả title/company và fullName/dateOfBirth/gender bằng
`{line,value}`, kỳ bằng `period: {line,text}` và `ongoing`, location bằng
`{line,endLine,value}`, summary bằng các khoảng `{startLine,endLine}`.
`line` và `value`/`text` không biết dùng null; `endLine` dùng null khi địa chỉ
không vắt dòng, summary vắng dùng `[]`. Gender vẫn chỉ nhận `MALE/FEMALE/OTHER`;
giá trị chuẩn hóa từ token Nam/Nữ/Khác/Male/Female/Other đứng riêng hoặc có nhãn
trên đúng dòng nguồn. Evidence gender là token gốc, không phải enum chuẩn hóa.

Code chỉ đối chiếu value với đúng dòng chỉ định, không tìm dòng kề;
không phân biệt hoa thường và giữ matcher dung sai khoảng trắng/dấu câu của
personal hiện có. Evidence là `page/start/end/text` của chính chuỗi con khớp
trong nguồn, không phải cả dòng. ID ngoài bảng hoặc value/text không khớp sinh
`QUOTE_NOT_FOUND.<field>` và bỏ field đó. Model phải tự bỏ nhãn `Address:`,
`Position:`, `Company:` và chọn giá trị ngắn; code không tự cắt nhãn.
Location có `endLine` được khớp trên tối đa 3 dòng liên tục cùng trang, bắt đầu
tại dòng `line`; evidence giữ cả xuống dòng bên trong chuỗi con. Prompt cấm
đưa số điện thoại/email vào location.

`period.text` chỉ là cụm ngày nguyên văn. Code đọc ngày và marker hiện tại
chỉ từ đoạn khớp đó; chỉ cho nối sang dòng kế khi điều kiện nối kỳ cho phép,
cùng trang và offset liền nhau. Với `dates=v2`, giữ quy tắc A2 không nối vào
dòng được record khác tham chiếu. Ngày sinh cũng chỉ parse value đã khớp.
Giữ kiểm tra ngày không hợp lệ, thứ tự kỳ và quy tắc gender E8: giá trị phải
đứng riêng hoặc có nhãn rõ ràng trên dòng chỉ định. Summary nối nguyên văn
các dòng theo thứ tự, qua trang liền kề, tối đa 8 evidence/6000 ký tự.

Áp dụng cho `blocks` và `whole`; lời gọi whole chỉ lấy experiences, personal
luôn từ header riêng. Version là `llm-extraction-prompt/lines-2` hoặc
`llm-extraction-prompt/whole-lines-2`, giữ thứ tự hậu tố `-clean`, `-lean`, `-xp`,
`-trim`/`-trims` theo cờ.
Fallback whole sang blocks vẫn giữ version whole của tiến trình. `pull` dùng
version đã chốt khi khởi động cho claim/submit. Kết quả vẫn là evidence
`page/start/end/text`, không cần đổi backend. Chỉ chủ dự án quyết định đổi
mặc định sau khi bench chứng minh độ chính xác ít nhất bằng `quote`.

Test tổng hợp nằm ở `tests/test_o5_lines.py` và `tests/test_o10_lines_v2.py`.
Các khóa hash quote giữ nguyên; chỉ khóa hash prompt lines của A1 đổi theo lines-2.

## Tên công ty/chức danh gọn (A1)

`CVC_LLM_NAME_STYLE=raw|clean` mặc định `raw`: giữ nguyên từng byte prompt,
schema và request provider. Có thể đặt bằng `--name-style` cho `run`/`pull`,
môi trường hoặc `.env`, theo thứ tự ưu tiên CLI > môi trường > `.env`;
`bench --config` nhận cùng key. Giá trị khác trả `INVALID_NAME_STYLE`;
`pull` thêm tên key, không in giá trị. Event `worker_start` ghi `name_style`.

`clean` thêm một đoạn chỉ dẫn tiếng Anh vào prompt kinh nghiệm của whole,
blocks và evidence `lines`; prompt personal giữ nguyên. Giá trị vẫn phải
là chuỗi con nguyên văn, liên tục trong CV: chọn đoạn ngắn nhất là tên,
không ghép phần rời nhau; tên vắt dòng giữ nguyên văn bản nguồn.

- Công ty: giữ tên pháp nhân/thương hiệu gọn; bỏ nhãn `Company:`, mô tả
  sau `|`, ngoặc mô tả, địa điểm/tập đoàn mẹ trước hoặc sau dấu phẩy/gạch.
  Giữ tên pháp nhân/tập đoàn mẹ trong ngoặc ngay sau tên.
- Chức danh: bỏ nhãn `Position:`, lấy phần chức danh trong `Work as X in Y`,
  bỏ mô tả cuối `for ...`/`consults for ...` và ngoặc dài; giữ viết tắt/kênh
  ngắn trong ngoặc. Không nối tên công ty vào chức danh.
- Thăng tiến `A -> B` trong cùng công ty thành hai record; vị trí con có
  năm riêng có record và kỳ riêng. Nếu nguồn chỉ có một kỳ, có thể dùng
  chung đoạn trích kỳ đó.

Version thêm `-clean` ngay sau version cơ sở, trước `-lean`, `-xp`, `-trim`
hoặc `-trims`, ví dụ `llm-extraction-prompt/whole-2-clean`,
`llm-extraction-prompt/3-clean-lean`, `llm-extraction-prompt/lines-2-clean`.
Version lấy từ cấu hình đã chốt của tiến trình, không theo kết quả từng CV.

Mọi cấu hình đều có issue nội bộ `PERSONAL_EMPTY` khi lời gọi personal header
trả JSON đúng schema nhưng không còn giá trị personal nào sau validation,
trong khi nguồn gửi vào có ít nhất một chữ (`isalpha`). Áp dụng cho header
ở blocks, whole và evidence `lines`, tối đa một lần mỗi tài liệu. Không kiểm
tra personal từ lời gọi whole vì giá trị đó bị bỏ; header riêng cung cấp
personal. Bỏ qua lỗi provider, JSON sai/schema sai và đầu ra bị cắt ở header.
Chữ trong nhãn dòng/trang của `lines` không tính là chữ trong CV.
Issue được đếm trong log pull, `run-summary.json` và bench
`issues.PERSONAL_EMPTY`; không gửi backend và không đổi giá trị gửi backend.
Test tổng hợp A1 nằm ở `tests/test_a1_clean_names.py`, gồm khóa SHA-256 cho `raw`.

## Định dạng ngày kinh nghiệm mở rộng (A2)

`CVC_LLM_DATES=v1|v2|v3` mặc định `v1`, giữ nguyên cách đọc ngày hiện có.
Bật `v2` qua `--dates v2` cho `run`/`pull`, môi trường hoặc `.env`, theo thứ tự
ưu tiên CLI > môi trường > `.env`; `bench --config` nhận cùng key qua
`BENCH_ENV_KEYS`. Giá trị khác trả `INVALID_DATES`; `pull` thêm tên key
`CVC_LLM_DATES`, không in giá trị đã nhập. `.env.example` đặt
`CVC_LLM_DATES=v2` (mặc định của code vẫn là `v1`).

Chỉ ngày kinh nghiệm dùng v2; ngày sinh và nhận diện ngày của segmenter vẫn
giữ v1. Kết quả kinh nghiệm vẫn chỉ có `YYYY` hoặc `YYYY-MM`:

- Tên tháng tiếng Anh đầy đủ/viết tắt, kể cả `Sept`, với năm hai chữ số:
  `May 21 – Jul 23` → `2021-05` đến `2023-07`, `Aug 19` → `2019-08`.
  Cho phép dấu chấm hoặc nháy `'`/`’` cạnh tên tháng/năm. Năm `yy` thành
  `20yy` nếu `yy ≤ (năm hiện tại % 100) + 1`, còn lại thành `19yy`.
  Mọi kết quả phải nằm trong 1950–2100 như v1; bỏ qua năm ngoài khoảng này.
  Ví dụ năm hiện tại 2026: `Jan 27` → `2027-01`, `Jan 99` → `1999-01`;
  `Jan 28`, `Jan 45` và năm trần `1932` không tạo token ngày.
  Ngày đầy đủ như `May 21, 2019` hoặc `May 21 2019` vẫn cho `2019-05`;
  không đọc `Mar 21st` thiếu năm thành tháng/năm. Khi cùng quote/dòng có
  năm bốn chữ số trong 1950–2100, không đọc thêm năm hai chữ số: ví dụ
  `May 21 – Jun 3, 2019` chỉ cho `2019-06`, giống v1.
- Tháng.năm với khoảng trắng quanh dấu chấm: `08.2022`, `08. 2022`,
  `08 .2022` → `2022-08`; `2019 – 08. 2022` giữ năm bắt đầu và tháng kết thúc.
  Chỉ dạng tháng.năm bị bỏ qua khi có nhãn `page`, `p.`, `trang`, `tr.`;
  `Nha Trang 2019 – 2021` vẫn giữ cả hai năm. Bỏ qua phần nằm trong chuỗi
  số dài như `12.08. 2022`; vẫn loại số điện thoại và giờ như `08:20`.
  Dấu chấm sau năm như `2019. 2020` vẫn giữ cả hai năm giống v1.
- Dấu xen giữa tên tháng và năm: `Sep’- 2010`, `Sept'-2010` → `2010-09`,
  `Apr - 2016` → `2016-04`, `Feb – 2017` → `2017-02`.
- Kỳ mở cuối thiếu từ chỉ hiện tại: `08.2022 -` hoặc `2022 –` chỉ có ngày
  bắt đầu, ngày kết thúc `null`, `ongoing=false`.
- Tháng viết sai như `Arp 2006`, `Decem 2006` chỉ cho `2006`; không sửa
  chính tả hoặc đoán tháng. Nếu model trả `2006-04` nhưng quote chỉ chứng minh
  năm `2006`, v2 hạ độ chính xác xuống `2006`. V1 vẫn từ chối giá trị đó.

Trong evidence `lines`, v2 không nối kỳ sang dòng evidence được mục khác
chỉ định. V1 giữ hành vi nối dòng hiện có, kể cả trường hợp hai dòng chỉ có
năm liền nhau bị nối nhầm; test A2 ghi nhận khác biệt này.
Quy tắc thận trọng giữ cả dòng được model chỉ định và dòng title/company
được tìm thấy ở lân cận; tham chiếu nhầm có thể làm bỏ nối kỳ hợp lệ.

`promptVersion` không đổi vì cờ ngày không đi vào prompt. Cờ chỉ được ghi
trong cấu hình bench/run (`run-summary.json` có `dates`), không thêm vào
payload backend hay event khởi động pull. Luồng pull đã truyền config vào
pipeline nên không cần sửa `pull.py`. Ngày kinh nghiệm giữ giới hạn năm
1950–2100 của backend, kể cả sau khi chuyển năm hai chữ số bằng pivot.
Test tổng hợp ở `tests/test_a2_dates.py`; kiểm tra parser dùng `current_year=2026`.

### Parse ngày chịu lỗi (E13 A)

Bật `CVC_LLM_DATES=v3` hoặc `--dates v3` để bổ sung token vào v2; token cũ,
kể cả năm đứng riêng, vẫn được chấp nhận. V1/v2 giữ nguyên hành vi; ngày sinh
và segmenter vẫn dùng v1. V3 chỉ đọc phần ngày có trong nguồn, không đoán phần thiếu:

- Tiền tố duy nhất từ ba chữ của tên tháng tiếng Anh ngay trước năm bốn chữ số:
  `Decem 2020` → `2020-12`, `Septem 2020` → `2020-09`, `Febr 2020` → `2020-02`,
  `Novem 2020` → `2020-11`. Cho phép dấu chấm, phẩy, nháy, khoảng trắng hoặc
  dấu `-`/`–`/`—` như v2 giữa tháng và năm.
- Hoán đổi đúng một cặp chữ liền kề trong viết tắt ba chữ, chỉ nhận ánh xạ duy nhất:
  `Arp 2020` → `2020-04`, `Mya 2020` → `2020-05`, `Jna 2020` → `2020-01`.
  Không sửa `Arm`, `Ram`, `Mayor`, không ăn giữa từ và không nhận `Decem` thiếu năm.
- Khoảng trắng quanh dấu phân cách tháng/năm: `Tháng 3/ 2020`, `T3/ 2020`,
  `03/ 2020`, `3 - 2020` → `2020-03`; `tháng 12 / 2019` → `2019-12`.
  Không tạo ngày lồng trong `2018 - 2020` hoặc `03/2019 - 05/2020`.
- Riêng evidence `quote`, ngày bắt đầu theo sau ngay bằng dấu cuối kỳ
  `-`/`–`/`—`/`~`/`→` (có thể có khoảng trắng) được coi là đang làm khi model
  trả `ongoing=true` và `end=null`. Ví dụ `08.2022 -`, `03/2021 –`;
  `end` khác `null` bị từ chối bằng `QUOTE_NOT_FOUND`. `08.2022 - 2023` là
  kỳ đóng. Evidence `lines` không suy ra đang làm từ dấu cuối kỳ.

Nếu nguồn chỉ chứng minh năm, v3 hạ tháng model trả về xuống năm như v2;
nếu token đã chứng minh tháng thì không nhận tháng khác. Test tổng hợp ở
`tests/test_e13_dates.py`.

## So khớp trích dẫn chịu lỗi (E13 B)

`CVC_LLM_QUOTE_MATCH=strict|tolerant` mặc định `strict`, giữ nguyên hành vi cũ.
Dùng `--quote-match tolerant` cho `run`/`pull`, môi trường, `.env` hoặc
`bench --config`; ưu tiên CLI > môi trường > `.env`. Giá trị khác báo
`INVALID_QUOTE_MATCH`; pull kèm tên key `CVC_LLM_QUOTE_MATCH`, không in giá trị.
Run summary ghi `quote_match`; sự kiện pull `worker_start` ghi cùng cờ.

`tolerant` chỉ áp dụng title/company/period kinh nghiệm, luôn thử strict trước:

- NFC theo cụm Unicode, dấu nháy cong `‘’`/`“”` tương đương nháy thẳng,
  `–`/`—`/`‐` tương đương `-`, gộp khoảng trắng/NBSP và casefold không tăng độ dài.
- Chỉ quote mode: nếu quote không tìm thấy hoặc không chứa value, tìm span của
  value trong block. Nhiều lần xuất hiện thì chọn lần gần period quote nhất,
  ưu tiên cùng trang; không có period thì chọn lần đầu. Không áp dụng bước này
  khi value sau NFC và strip dưới 3 ký tự hoặc title chỉ có một từ. Span được
  chọn phải có ranh giới chữ/số ở hai đầu, không lấy phần giữa của một từ.
- Lines mode chỉ dùng NFC/dấu câu trên những dòng đã tham chiếu, không tìm value
  ở dòng khác. Personal fields không đổi. Kiểm ngày/ongoing của period dùng
  bản NFC khi tolerant; evidence và offset vẫn lấy từ raw.

Evidence luôn là một lát cắt raw liên tục, offset theo code point, không cắt giữa
cụm Unicode; value tên lấy nguyên chuỗi raw (kể cả NFD), tương thích `name_trim=on`.
Mỗi field cần nới so khớp ghi `QUOTE_MATCH_RELAXED` với field title/company/period
để đếm trong báo cáo; issue này không gửi trong payload pull và không đổi fallback.
Không tìm thấy chuỗi có trong nguồn vẫn trả `QUOTE_NOT_FOUND`.

## Prompt tách vai trò và cắt hậu tố công ty (E13 C)

`CVC_LLM_PROMPT_RULES=v1|v3|v4` mặc định `v1`: prompt và `prompt_version` cũ giữ
nguyên. Dùng `--prompt-rules v3` cho `run`/`pull`, môi trường, `.env` hoặc
`bench --config` để bật v3; ưu tiên CLI > môi trường > file. Giá trị khác trả
`INVALID_PROMPT_RULES`; pull kèm tên key `CVC_LLM_PROMPT_RULES`, không in giá trị.
Run summary và sự kiện pull `worker_start` ghi `prompt_rules`.

V3 thêm một khối chỉ dẫn trước dữ liệu CV cho cả blocks, whole và lines;
prompt personal giữ nguyên. `prompt_version` thêm `-r3` sau các hậu tố hiện có.
Chỉ dẫn yêu cầu tách chức danh ghép thành hai record khi đó là hai vai trò khác
nhau, giữ chung công ty và period; mỗi title vẫn là một đoạn nguyên văn liền mạch.
Không tách phạm vi/đơn vị/kênh của một vai trò, ví dụ
`Director, Digital Commerce`, `Sales Supervisor | Modern Trade Channel`,
`Manager, Product Marketing – Kitchen Appliances`, `QA, QC, R&D supervisor`.
Company phải là tên tổ chức; với `X at/of Y` chọn Y, không chọn mô tả, địa điểm
hoặc kỹ năng. Quét toàn bộ CV hai cột, bảng tóm tắt và chi tiết, kể cả đầu trang;
mỗi vị trí chỉ liệt kê một lần.

Khi đồng thời `name_trim=on` và `prompt_rules=v3`, code cắt hậu tố title sau
` – `, ` - ` hoặc ` | ` nếu hậu tố khớp tên lõi company sau khi bỏ từ pháp lý,
dấu câu và khác biệt hoa/thường, với tên lõi còn ít nhất 3 ký tự chữ/số.
Không coi `Co` trong tên như `Co-op Mart` là từ pháp lý. Quy tắc mới không cắt
hậu tố phạm vi/kênh; các luật cắt cũ tại ` / ` và ` | ` vẫn chạy. Ví dụ tổng hợp
`Sales Lead – Northwind Trading Co., Ltd` với company `NORTHWIND TRADING`
trở thành `Sales Lead`; `Manager, Product Marketing – Kitchen Appliances` giữ nguyên.
Kết quả rỗng giữ nguyên tên; evidence và offset luôn là lát cắt raw.
Test tổng hợp và SHA256 v3 ở `tests/test_e13_prompt_rules.py`; SHA256 cũ không sửa.

V4 (E13.1) bật bằng `CVC_LLM_PROMPT_RULES=v4` trong môi trường, `.env` hoặc
`bench --config`; prompt personal, v1/v3 và mặc định giữ nguyên. `prompt_version`
thêm `-r4` (whole + clean + xp: `llm-extraction-prompt/whole-2-clean-xp-r4`).
V4 kế thừa v3 và thay bốn quy tắc:

- Chỉ tách chức danh ghép khi mỗi phần là chức danh hoàn chỉnh có danh từ vai trò;
  không tách riêng phạm vi, kênh, ngành hàng hay hình thức làm việc.
- Chỉ lấy việc làm có tổ chức tuyển dụng, kể cả freelance/cố vấn/dự án tư vấn
  được liệt kê như việc làm; loại chức vụ hội/CLB, diễn giả/khách mời, trainer
  nội bộ phụ, tình nguyện và giải thưởng.
- Khoảng ngày mở cuối dòng như `03.2021 -` là đang làm. Với `DATES=v3`, quote
  thỏa kiểm tra khoảng mở và kết thúc dòng nguồn, `end=null`, `ongoing=false`
  được sửa thành `ongoing=true`, ghi `ONGOING_FROM_OPEN_RANGE` ở field `ongoing`.
  Lines chỉ chép nguyên period gồm dấu gạch, không suy ra ongoing từ khoảng mở.
- Hậu kiểm bỏ mảnh chức danh thuộc danh sách cố định khi có chức danh khác
  không phải mảnh, cùng công ty sau chuẩn hóa lỏng và cùng `(start, end, ongoing)`
  không rỗng; ghi `TITLE_FRAGMENT_DROPPED` ở field `title`. Mảnh đứng riêng,
  khác công ty/kỳ hạn và chức danh viết tắt hợp lệ được giữ.

Hai mã issue chỉ chứa mã và tên field, không chứa nội dung nguồn. Khi `NAME_TRIM=on`,
v4 dùng cùng luật cắt tên của v3. Prompt v4 giữ luật clean nhưng bỏ ví dụ clean cũ,
chỉ dùng ví dụ được duyệt trong brief E13.1. Test tổng hợp và SHA256 v4 ở
`tests/test_e13_1_title_rules.py`.

## Cắt tên bằng quy tắc sau validation (A4)

`CVC_LLM_NAME_TRIM=off|on` mặc định `off`. Có thể đặt trong môi trường,
`.env`, `bench --config`, hoặc dùng `--name-trim on` cho `run`/`pull`.
Thứ tự ưu tiên: CLI > môi trường tiến trình > `.env`. Giá trị khác báo
`INVALID_NAME_TRIM`, không ghi lại giá trị đã nhập.

Khi bật, chỉ tên công ty/chức danh kinh nghiệm đã có evidence hợp lệ được cắt.
Công ty được cắt trước, rồi chức danh dùng tên công ty đã cắt của cùng mục.
Quy tắc bỏ nhãn, mô tả, đuôi công ty và phần phân cách theo brief A4; kết quả
luôn là một chuỗi con liên tục, nguyên văn. Khoảng trắng/xuống dòng chỉ được
gộp khi so khớp; ký tự `\n` bên trong kết quả vẫn được giữ. Evidence cùng trang
được thu hẹp `start`/`end`/`text` để text trùng chính xác giá trị trả về,
kể cả khi quote ban đầu dài hơn giá trị. Không cắt personal.

Quy tắc 5 theo diễn giải đã duyệt: chọn cụm hậu tố pháp nhân hợp lệ **đầu tiên**
có phần đuôi cần bỏ; các hậu tố liên tiếp như `CO., LTD` hoặc `GROUP COMPANY`
là một cụm. Giữ ngoặc ngắn, dấu chấm cuối và toàn bộ tên tiếng Việt bắt đầu
`Công ty TNHH`/`Công ty Cổ phần`. Hậu tố mở đầu dùng dạng chữ hoa cố định để không
nhận nhầm từ tên riêng như `Northgate Marketing Group VN`. Với chức danh,
quy tắc 12 chạy trước 10 để bỏ cả dấu nối, kể cả ` at `.
“Chữ HOA khác” ở quy tắc 5 là từ viết hoa toàn bộ; `ACME JSC Hanoi` không bị cắt.

Cờ `off` giữ kết quả, payload và prompt như trước; `promptVersion` không đổi.
`run-summary.json` thêm trường nội bộ `name_trim` (`off` khi không có config),
bao gồm các lượt warmup/đo của bench. Log khởi động pull ghi cờ bên cạnh
`name_style`. Cờ không được thêm vào payload backend.
Test tổng hợp: `tests/test_a4_name_trim.py`.

## Gọn đầu vào model (O6)

| Biến | Mặc định | Giá trị |
| --- | --- | --- |
| `CVC_LLM_TRIM_INPUT` | `false` | `true`/`false` |
| `CVC_LLM_TRIM_SECTIONS` | `false` | `true`/`false` |
| `CVC_LLM_TRIM_PHRASES` | trống | danh sách cả dòng phân tách bằng `\|` |

Cấu hình qua môi trường hoặc `.env`, chưa có tham số CLI; `bench --config`
nhận cả ba key. `TRIM_INPUT=false` giữ nguyên từng byte prompt và request như
trước O6, kể cả khi hai tùy chọn còn lại được đặt. Cờ chỉ nhận `true`/`false`;
lỗi cấu hình `pull` chỉ ghi tên key và mã lỗi cố định, không ghi giá trị đã nhập.

Khi bật, chỉ text trong lời gọi kinh nghiệm (`whole`, `blocks` và fallback)
được gọn lại. Lời gọi personal từ header luôn dùng nguyên text hiện tại.
Raw text, spans và offset dùng cho evidence không bị sửa.

- So riêng ba dòng không rỗng đầu trang với đầu trang, cuối trang với cuối
  trang, sau khi gộp khoảng trắng và so khớp không phân biệt hoa thường.
  Tài liệu có từ ba trang `ok` yêu cầu lặp trên ít nhất ba trang; tài liệu hai
  trang yêu cầu hai trang. Giữ lần đầu, bỏ ở cùng mép trang những trang sau.
  Nội dung giữa trang không bị bỏ chỉ vì trùng header/footer.
- Chỉ bỏ số trang có 1–3 chữ số và không vượt tổng số trang `ok`; với `X/Y`,
  `X of Y`, `Page X of Y`, `Trang X/Y`, yêu cầu `1 ≤ X ≤ Y ≤ số trang ok`,
  `Y ≤ 999`. Dạng `- X -` cũng phải nằm trong giới hạn số trang.
  Giữ năm và tháng/năm như `2020`, `09/2020`, `12/2019`, `2020-09`.
  Bỏ dòng chỉ có ký hiệu/khung, và cụm cấu hình khớp cả dòng sau
  strip, không phân biệt hoa thường. Ví dụ:
  `CVC_LLM_TRIM_PHRASES=© example.vn|Private and Confidential`.
- Gộp khoảng trắng/tab trong dòng thành một khoảng; giữ tối đa một dòng trống
  liên tiếp. Với evidence `lines`, vẫn giữ số `[L<n>]` toàn cục của O5, có thể
  có khoảng trống; bảng ID luôn trỏ về span nguồn chưa sửa.
- `TRIM_SECTIONS=true` chỉ có hiệu lực khi bật `TRIM_INPUT`: bỏ từ heading
  chắc chắn thuộc `OTHER_HEADINGS` tới heading được nhận diện kế tiếp, dùng
  cùng quy tắc thận trọng như segmenter. Không bỏ prose hoặc heading chưa chắc
  chắn; `Projects` trong kinh nghiệm giữ quy tắc hiện có. Cờ này mặc định tắt
  vì rủi ro bố cục CV hai cột.

Version thêm `-trim` hoặc `-trims` khi bỏ section, sau các hậu tố O4/O5.
Block rỗng sau trim không gọi model, vẫn hoàn tất bước tiến độ.
Số đo `chars_before`/`chars_after` qua callback `on_trim` chỉ tính lời gọi
kinh nghiệm thực sự gọi model, không tính lời gọi personal hoặc block rỗng.
Việc nối số đo vào log pull và run-summary vẫn chờ mở phạm vi sửa file.
Chỉ chủ dự án bật sau khi đo bằng bench trên dữ liệu đã duyệt.
Test tổng hợp O6 ở `tests/test_o6_trim.py`; không thay các hằng hash hiện có.

## Đo vòng đời CV (E11)

`OllamaProvider.last_metrics` được reset trước mỗi lời gọi. Khi response có số
nguyên không âm, provider giữ `prompt_tokens`, `output_tokens`, `prompt_ns`,
`output_ns`, `load_ns`, `total_ns`; `done_reason` chỉ nhận mã cố định của Ollama.
Số vượt `2**53`, boolean, chuỗi và số thực bị bỏ qua. Không đổi body request,
prompt, schema hay kết quả trích xuất. Lỗi hoặc response thiếu metrics không
dùng lại số của lời gọi trước.

Log `extraction_block` thêm `prompt_tokens`, `output_tokens`, `prompt_s`,
`output_s`, `load_s`, `tok_s` khi có; thời gian Ollama đổi từ nano
giây sang giây. `tok_s = output_tokens / output_s`, bỏ khi mẫu số bằng 0 hoặc
thiếu. `seconds` vẫn là thời gian đo bên ngoài lời gọi và validation hiện có.
Không log `done_reason`, nội dung response hoặc field tùy ý từ provider.

CLI `run` thêm `llm_calls` và `llm_metrics` vào `run-summary.json`, quan sát
từng lời gọi qua wrapper riêng trong CLI, kể cả whole mode và fallback.
Summary còn có `total_s` từ `total_duration` của Ollama.
Mỗi metric có `count`, `total`, `average`, `p50`, `p90`. Thiếu số thì không tính
vào mẫu số; không có mẫu thì trung bình/phân vị là `null`, tổng là 0.
`tok_s.average` là TB tốc độ từng lời gọi; `tok_s.total` chỉ là tổng các mẫu
tốc độ, không phải tốc độ chung của batch. Không thay đổi file input.

Lệnh báo cáo chỉ đọc ba file log text hiện có, không gọi backend hoặc model:

```powershell
$env:PYTHONPATH='src'
py -3.14 -m cv_compass_llm lifecycle-report --backend-log backend.log --ocr-log ocr.log --llm-log llm.log
py -3.14 -m cv_compass_llm lifecycle-report --backend-log backend.log --ocr-log ocr.log --llm-log llm.log --json
```

Backend dùng timestamp ISO ở đầu dòng; OCR dùng `timestamp=… event=…`;
llm-worker dùng `YYYY-MM-DD HH:MM:SS LEVEL event=…`. Timestamp llm-worker là
giờ local: chạy báo cáo với cùng múi giờ của tiến trình đã ghi log. Các đồng hồ
tiến trình cần đồng bộ để tính khoảng giữa các dịch vụ. Giữ đủ các file log
xoay vòng của cùng cửa sổ đo trước khi ghép; lệnh nhận một file cho mỗi dịch vụ.
OCR JSON không thuộc định dạng đầu vào của lệnh này.

Báo cáo ghép backend/OCR theo `documentId` và OCR `jobId`; job OCR và job
mapping được giữ riêng. `attempt=<8 ký tự>` ghép với prefix của UUID
`attemptId` backend. Prefix trùng hoặc attempt không có mốc backend được đếm
trong `unmatched_llm`, không đoán danh tính. ID document/job chỉ nhận số nguyên
dương hoặc UUID chuẩn, không phát lại chuỗi tùy ý từ file log.

- `ocr_wait_s`: `OCR_ENQUEUED` → `OCR_CLAIMED`; thiếu claim thì dùng
  `PIPELINE_STARTED` đầu tiên. `ocr_s` cộng thời gian các lần OCR kết thúc,
  ưu tiên `PIPELINE_FINISHED.durationMs`, sau đó hiệu timestamp start/finish.
  `ocr_runs` và `pages` giữ số đo từng lần/từng trang.
- `mappings`: mỗi job có `wait_s` từ `MAPPING_ENQUEUED` tới claim đầu tiên,
  `publish_wait_s` từ completed/remote accepted tới publication đầu tiên
  của chính job đó. `calls` giữ từng lời gọi LLM, UUID attempt, block và metrics.
- `total_s`: `DOCUMENT_STORED` đầu tiên tới publication `PUBLISHED`/`PROPOSED`
  đầu tiên. `SKIPPED` được đếm riêng, không tính CV hoàn tất; ledger
  `SUPERSEDED` được log thành `status=SKIPPED errorCode=SUPERSEDED`.
- Tổng hợp có TB, p50 (trung vị), p90 (nội suy tuyến tính tại `(n-1)*0.9`).
  CV/giờ = số document hoàn tất × 3600 / cửa sổ từ stored sớm nhất tới
  publication muộn nhất của các document hoàn tất; mỗi document chỉ tính một lần.

Khoảng thiếu mốc hoặc âm là `null` trong JSON và `-` trong bảng. Dòng không
parse được (kể cả dòng trống) chỉ tăng `ignored_lines` theo nguồn. Log hợp lệ
không thuộc vòng đời không tạo số đo; mốc OCR không ghép được tăng
`unmatched_ocr`. Không in lại dòng hỏng, nội dung nguồn hoặc đường dẫn đầu vào.
Đầu ra chỉ có tên cột/metric cố định, ID và số; không có nội dung CV.

Hai test khóa byte dùng fixture tổng hợp cố định: SHA-256 body `/api/chat`
trong `tests/test_ollama.py` và SHA-256 `compact_result` trong
`tests/test_e11_baseline.py`. Hằng hash được chốt trước khi sửa provider E11,
đối chiếu serializer E10 tại base `ea16dc415d9947e34a437c557826d590e40d5c18`.
Sandbox triển khai không có Python nên chưa chạy xác nhận hash trên code E10;
cần verifier xác nhận mốc đó trước khi dùng làm bằng chứng hồi quy cho task sau.

## Chặn tràn context (O9)

`CVC_LLM_CTX_GUARD=false` là mặc định. Bật bằng `true` trong môi trường hoặc
`.env`, hay `--ctx-guard true` cho `run`/`pull`; `bench --config` cũng nhận key
này. Thứ tự ưu tiên là CLI > môi trường tiến trình > `.env`. Khi tắt, prompt,
schema, tham số gọi provider và từng byte request Ollama giữ nguyên; HTTP lỗi
không đọc body để phân loại context. `promptVersion` không đổi.

Khi bật, mỗi call whole, header hoặc block được coi là tràn nếu có một trong
ba điều kiện:

- HTTP 400/500 của Ollama nêu rõ độ dài vượt giới hạn: `context length`,
  `context window`, `context size` hoặc `input length` (kể cả `input_length`,
  `input-length`) theo ngay sau bởi `exceed`, `exceeds`, `exceeded`, `too long`
  hoặc `too large`; cho phép xen `is`, `was`, `has been`. Cũng nhận cụm
  `prompt is too long`. Không phân biệt hoa thường, khoảng trắng có thể thay
  đổi. Các từ riêng lẻ `exceeds`, `too long`, `num_ctx` không đủ; lỗi như
  `invalid option num_ctx` hoặc `request too long` vẫn là `OLLAMA_HTTP_<code>`:
  pipeline ghi `PROVIDER_ERROR`, không retry, pull đánh dấu attempt thất bại.
  Provider chỉ đọc tối đa 4096 byte để nhận diện rồi đóng response, trả mã cố
  định `OLLAMA_CONTEXT_OVERFLOW` khi khớp; không giữ hoặc log body.
- `last_metrics.prompt_tokens + output_tokens >= num_ctx - 32`, với context
  hiệu lực của chính call đó. Thiếu context hoặc một trong hai số token thì
  bỏ qua điều kiện này.
- `done_reason=length` và không đặt `CVC_LLM_MAX_OUTPUT_TOKENS`. Nếu đã đặt giới
  hạn đầu ra, `length` vẫn theo hành vi `OUTPUT_TRUNCATED` hiện có, trừ khi
  call đồng thời thỏa điều kiện tràn khác.

Toàn bộ response tràn bị bỏ trước validation: không lấy giá trị một phần,
không phát sinh lỗi validation hoặc `OUTPUT_TRUNCATED` từ response đã bỏ.
Mỗi đơn vị chỉ retry tối đa một lần, dùng cùng prompt/schema/timeout và bậc
context kế tiếp trong `8192 → 16384 → 24576 → 32768`; khi
`CVC_LLM_CTX_FINE_TIERS=true`, thêm bậc `12288` sau `8192`.

Whole vẫn chọn bậc ban đầu bằng `ceil(len(prompt) / ctx_chars_per_token) + 4096`.
Nếu retry vẫn tràn hoặc không có bậc cao hơn, ghi `WHOLE_TOO_LONG` và chuyển
sang blocks. Header/blocks bắt đầu như trước, không truyền `num_ctx` riêng;
context hiệu lực là `CVC_LLM_NUM_CTX`. Retry chọn bậc nhỏ nhất lớn hơn context
đó; nếu context chưa biết thì dùng 8192 làm mốc chọn retry. Tràn sau retry hoặc
hết bậc tạo `CONTEXT_OVERFLOW.personal` / `CONTEXT_OVERFLOW.experiences`, bỏ
giá trị của call đó. Issue này chỉ được đếm trong log, không gửi backend.
Lỗi provider khác giữ cách xử lý hiện có.

Log `extraction_block` có `num_ctx` khi biết context hiệu lực của call cuối,
và `ctx_retry=1` nếu đã retry. `seconds` của đơn vị bao gồm các call bị bỏ;
metrics trên dòng này lấy từ call cuối. Mỗi call bị bỏ có thêm một event
`ctx_discarded` chứa `attempt`, `num_ctx` khi biết, `seconds` riêng và metrics
số theo allowlist E11 (`prompt_tokens`, `output_tokens`, các thời gian giây,
`tok_s` khi có). Không log prompt, nội dung CV, response hoặc body lỗi.
`ctx_discarded` chỉ phục vụ kiểm tra call bị bỏ; lifecycle-report không cộng
thêm thời gian đó lần nữa. Event config có `ctx_guard=0|1`.

`run-summary.json` có `ctx_retry` (tổng số lần retry) và `num_ctx_counts` (đếm
mỗi CV một lần theo context cuối lớn nhất trong các đơn vị của CV, kể cả
fallback model). `bench` cộng các run được đo, xuất `ctx_retry` và
`num_ctx_counts.<tier>`; không cộng warmup. `lifecycle-report` cộng `ctx_retry`
từ các `extraction_block` ghép được, và đếm mỗi document theo `num_ctx` lớn
nhất của các call cuối. Không biết context thì không thêm vào bộ đếm bậc;
log cũ không có các trường này vẫn đọc được.

Hành vi Ollama **0.40.x chưa được kiểm chứng (NOT VERIFIED)**: đầu vào vượt
context có thể trả lỗi hoặc bị cắt âm thầm. Guard xử lý cả lỗi nhận diện được
và tín hiệu metrics; triển khai/test O9 chỉ dùng fixture tổng hợp và mock,
không gọi Ollama thật.

## Chuẩn hóa tên công ty/chức danh

Chạy `python -m cv_compass_llm normalize --env-file <file.env> [--once] [--log-level INFO]`.
Lệnh dùng `CVC_LLM_BACKEND_URL`, Bearer `CVC_LLM_WORKER_TOKEN` chỉ từ môi trường tiến trình,
cùng cấu hình provider, `CVC_LLM_POLL_S`, `CVC_LLM_HTTP_TIMEOUT_S`,
`CVC_LLM_MAX_HTTP_ATTEMPTS`, `CVC_LLM_LOG_LEVEL` của `pull`. Backend phải bật normalization
và cấp quyền riêng cho token; chỉ dùng HTTP ở loopback, ngoài loopback cần HTTPS.
Không đọc OCR/CV đầy đủ. `CVC_NORM_BATCH` mặc định 50, chỉ nhận số nguyên từ 1 đến 50;
biến môi trường ưu tiên hơn dotenv. Claim `204` là chờ việc, `--once` kết thúc thành công.

Prompt `norm-1` chỉ chứa `id`, `kind`, `raw`, `contextCompany` nếu có, bảng mã/nhãn từ claim
và quy tắc ADR-0001. Tên giữ chính tả/dấu gốc, bỏ hậu tố; không dịch/thêm dấu/suy luận.
Parent phải có trong chuỗi gốc. Mỗi công ty một ngành; chức danh 1–2 nhóm nghề khác nhau,
một cấp bậc, scope chỉ khi nói rõ phạm vi; `OTHER` cần nhãn đề xuất tiếng Việt.
Worker kiểm tra schema chặt (khóa thừa làm hỏng cả lô), mã trong taxonomy và tên/parent
là chuỗi con phân biệt hoa thường sau chuẩn hóa Unicode NFC và gom khoảng trắng. Parent trùng
tên sau fold bị từ chối với `PARENT_SAME_AS_NAME`. `name`, `parent`, `proposedLabel` dài hơn
255 code point thành `LLM_FIELD_TOO_LONG`. Item thiếu/sai thành error theo mã cố định,
không bịa giá trị. Body `{token, results}` gửi tới `/internal/normalization/v1/results`
được giới hạn 65536 byte UTF-8; thay item dài nhất bằng `RESULT_TOO_LARGE` cho tới khi vừa.
`409 LEASE_LOST` bỏ lô và tăng bộ đếm, không làm lệnh thất bại; `503` retry cùng payload
với backoff khi lease còn hiệu lực. Submit `400`/`413` bỏ lô, tăng `dropped_batches` rồi
tiếp tục polling trong loop mode; `401`/`403` vẫn dừng. Không có heartbeat/gia hạn lease.

Thông thường mỗi lô chỉ gọi provider một lần. Khi `CVC_LLM_CTX_GUARD=true`, guard ước lượng
`ceil(ký tự prompt / CVC_LLM_CTX_CHARS_PER_TOKEN) + token dự trữ` so với `CVC_LLM_NUM_CTX`.
Token dự trữ dùng `CVC_LLM_MAX_OUTPUT_TOKENS`, mặc định 4096. Chỉ tách lô thành hai khi
ước lượng vượt context; nếu nửa lô vẫn quá lớn thì bỏ lô với lỗi provider, không submit.
Không dùng cascade model của extraction. Log chỉ gồm mã lỗi, số đếm và thời gian;
không chứa tên công ty/chức danh, raw, prompt hay response.

Đo không kết nối backend; mặc định Ollama local, API chỉ khi chủ dự án bật
`CVC_LLM_ALLOW_API=true` trong snapshot hoặc môi trường:

```text
python -m cv_compass_llm bench-norm --gold <gold-dir> --config local=<file.env> --repeat 2 --json
python -m cv_compass_llm bench-norm --gold <gold-dir> --taxonomy <taxonomy.json> --output <private-dir> --keep-raw
```

Chỉ đọc `*.norm.json` với `schemaVersion=normalization-gold/0-draft`, các mảng `companies`
(`raw`, `name`, `parent`, `industry`) và `titles` (`raw`, `contextCompany` tùy chọn,
`functions`, `seniority`, `scope`). Loại phiên bản khác; khử trùng chuỗi raw chính xác
theo kind, từ chối gold mâu thuẫn. Chỉ dùng dữ liệu tổng hợp khi phát triển/test.
Taxonomy mặc định đọc bản sao `backend/src/main/resources/catalog/taxonomy-v0.json`
theo vị trí repo, không phụ thuộc thư mục chạy; `--taxonomy` nhận cùng định dạng.
Đây chỉ là nguồn cho benchmark; `normalize` luôn lấy taxonomy từ claim.

`--config name=env` lặp được, cho phép khóa provider/extraction và `CVC_NORM_BATCH`,
cho API key của provider, không cho token worker/cấu hình backend; bỏ `--config`
thì dùng môi trường tiến trình, không đọc dotenv.
Normalize và bench-norm mặc định giới hạn output API 2000 token khi cấu hình trống.
Prompt/schema norm-1 giữ nguyên; OpenAI chỉ điều chỉnh bản sao schema gửi đi
(`oneOf` → `anyOf` cho hai nhánh object loại trừ nhau, bỏ `uniqueItems`), theo
[strict Structured Outputs](https://developers.openai.com/api/docs/guides/structured-outputs?api-mode=responses).
Mọi object đều cấm property ngoài schema và yêu cầu đủ property; local vẫn kiểm
đủ cấu trúc, function trùng/số lượng, taxonomy và nguồn theo schema gốc.
`--repeat` mặc định 1. Mỗi run xuất các số tổng hợp: tên strict (exact) và loose
(không phân biệt hoa thường/khoảng trắng/dấu, kể cả đ), parent exact, ngành, chức năng
micro precision/recall, cấp bậc, scope, mã lỗi item, số call và thời gian giây.
Item lỗi vẫn nằm trong mẫu số accuracy/recall. Không in raw hay tên/chức danh.
Lỗi provider (kể cả tràn context) làm các item của lô thành `PROVIDER_ERROR`, vẫn giữ mẫu số
và tiếp tục đo các lô sau. Dùng timing `bench-norm` để điều chỉnh `CVC_NORM_BATCH` và
`cv.catalog.normalization.lease-duration` của backend sao cho đủ thời gian gọi provider
và submit/retry trước khi lease hết hạn.
`--output` tùy chọn ghi summary, phải ở thư mục rỗng ngoài repo và ngoài nguồn gold.
`--keep-raw` mặc định tắt, bắt buộc `--output`, ghi response provider vào `*.raw.json`
như bench extraction; file này chứa chuỗi nguồn, chỉ giữ trong vùng dữ liệu riêng.
