# CV Compass — Chạy OCR worker, llm-worker (pull) và normalize

Cập nhật 12/12/2026 cho `develop` sau phase TF + TF-FIX (OCR 2.1, engine 3.0, GPT-6 Luna).
Mọi lệnh chạy trong **WSL Ubuntu-24.04**, trừ chỗ ghi PowerShell. Docker Desktop phải mở và báo "Engine running".
Token và file riêng tư **không commit, không gửi cho agent, không in ra màn hình**.

## 0. Tóm tắt

| Thành phần | Terminal | Token | Dấu vân tay trong `backend/.env.properties` |
|---|---|---|---|
| OCR worker | WSL 1 | `~/cv-ocr-private/worker.token` | `cv.ocr.integration.workers.local_worker.credential-sha256[0]` |
| llm-worker `pull` | WSL 2 | `~/cv-llm-private/worker.token` | `cv.mapping.remote.workers.local_llm.credential-sha256[0]` |
| llm-worker `normalize` | WSL 3 | **cùng file** với `pull` | `cv.catalog.normalization.workers.local_llm.credential-sha256[0]` (**cùng SHA** với dòng mapping) |

Thứ tự bật: DB → backend → OCR worker → pull → normalize → frontend.
Thứ tự tắt: frontend → pull/normalize → OCR worker (chờ UI hết `PROCESSING`) → backend.

---

## 1. Dựng profile OCR worker mới (làm 1 lần khi đổi code worker)

### 1.1 Cập nhật source
```bash
cd ~/cv-compass
git remote -v
git remote set-url origin https://github.com/happidude/cv-compass.git   # nếu còn hoangnguyen229
git fetch origin && git switch develop && git pull --ff-only
git status --short      # phải trống
git log -1 --oneline
```

### 1.2 Cất cấu hình cũ, giữ token OCR
```bash
cd ~/cv-ocr-private
OLD=old-$(date +%Y%m%d-%H%M); mkdir -p "$OLD" && chmod 700 "$OLD"
cp values.txt pipeline.toml pull.toml engines.json "$OLD"/
grep '^CRED_SHA=' "$OLD/values.txt" > values.txt
ls -la spool            # không được có halt.json / claim.json (nếu có: dừng lại, không xóa file spool, báo chủ dự án)
```

### 1.3 Build image
```bash
cd ~/cv-compass
umask 022
export PROFILE=local-v3-1
export BUILD=$HOME/cv-compass/worker/build/$PROFILE-$(date +%Y%m%d-%H%M)
echo "PROFILE=$PROFILE" >> ~/cv-ocr-private/values.txt
echo "BUILD=$BUILD"     >> ~/cv-ocr-private/values.txt
docker info --format 'Docker OK: {{.ServerVersion}}'
python3.14 worker/spikes/m6_2_hardening/build_baseline.py --output "$BUILD"
```
Lỗi build: `tail -n 40 "$BUILD"/*-build.log`. Lỗi `Permission denied` → `umask 022`, build lại với `$BUILD` mới.

### 1.4 Kiểm định image, lấy image-id / worker-commit
```bash
python3.14 worker/spikes/m6_2_hardening/verify_baseline.py --build "$BUILD"
# lỗi/hủy: python3.14 worker/spikes/m6_2_hardening/verify_baseline.py --cleanup-only --build "$BUILD"

export IMAGE_ID=$(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['worker'])" "$BUILD/images.json")
export WORKER_COMMIT=$(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['commit'])" "$BUILD/source-version.json")
python3 -c "import json,sys;print('dirty =',json.load(open(sys.argv[1])).get('dirty','MISSING'))" "$BUILD/source-version.json"   # phải False
export PY=$(ls -d "$BUILD"/host-venv-*/bin/python | head -1)
echo "IMAGE_ID=$IMAGE_ID"           >> ~/cv-ocr-private/values.txt
echo "WORKER_COMMIT=$WORKER_COMMIT" >> ~/cv-ocr-private/values.txt
echo "PY=$PY"                       >> ~/cv-ocr-private/values.txt
```

### 1.5 `pipeline.toml` (OCR ảnh xám) + fingerprint
```bash
cat > ~/cv-ocr-private/pipeline.toml <<TOML
mode = "diagnostic"
adapter = "docker"
docker_image = "$IMAGE_ID"
tesseract = "$BUILD/verification/tesseract"
models = "$BUILD/verification/models"
ocr_preprocess = "gray"
TOML

export FINGERPRINT=$(PYTHONPATH=$HOME/cv-compass/worker/src "$PY" -c "from pathlib import Path;from cv_compass_worker.config import Config;print(Config.load(Path('$HOME/cv-ocr-private/pipeline.toml')).fingerprint())")
echo "FINGERPRINT=$FINGERPRINT" >> ~/cv-ocr-private/values.txt
```
Sửa `pipeline.toml` dù 1 ký tự → tính lại fingerprint, sửa `pull.toml` và backend.

### 1.6 engines-json (OCR thử trên PDF giả)
```bash
cd ~/cv-compass
export PYTHONPATH="$PWD/worker/src:$PWD/worker/tests"
export CV_BASELINE_TRIAL=$(mktemp -d)

"$PY" - <<'PYEOF'
import hashlib, json, os
from pathlib import Path
from fixtures import native, scan, combine
root = Path(os.environ['CV_BASELINE_TRIAL']); build = Path(os.environ['BUILD'])
digital, scanned = root/'native.pdf', root/'scan.pdf'
native(digital); scan(scanned, build/'verification/font.ttf')
source = root/('a'*32 + '.pdf'); combine(source, [digital, scanned], blanks=1)
(root/'request.json').write_text(json.dumps(dict(
    type='request', schema_version='cv-compass.ocr/2.0', request_id='trial-001',
    document_id='synthetic-001', input_ref=source.name,
    expected_sha256=hashlib.sha256(source.read_bytes()).hexdigest(), profile='baseline-v1')))
PYEOF

"$PY" worker/run_worker.py --config "$HOME/cv-ocr-private/pipeline.toml" \
  --workspace "$CV_BASELINE_TRIAL" --request "$CV_BASELINE_TRIAL/request.json" \
  --output "$CV_BASELINE_TRIAL/result.json" \
  --verification-report "$CV_BASELINE_TRIAL/verification.json" \
  --synthetic-only 2>"$CV_BASELINE_TRIAL/receipt.json"
echo "worker_exit=$?"     # 0 hoặc 1 là được; 3 là lỗi

"$PY" -c "import json,sys;print(json.dumps(json.load(open(sys.argv[1]))['engines'],separators=(',',':'),ensure_ascii=False))" \
  "$CV_BASELINE_TRIAL/result.json" > ~/cv-ocr-private/engines.json
cat ~/cv-ocr-private/engines.json     # 1 dòng, bắt đầu {"python":"3.14.8", có đúng 3 model
rm -rf "$CV_BASELINE_TRIAL"           # chỉ chứa PDF giả
```

### 1.7 `pull.toml`
```bash
cat > ~/cv-ocr-private/pull.toml <<TOML
enabled = true
synthetic_only = false
local_only = true
origin = "http://127.0.0.1:8080"
credential_env = "CV_COMPASS_OCR_TOKEN"
spool_root = "$HOME/cv-ocr-private/spool"
pipeline_config = "$HOME/cv-ocr-private/pipeline.toml"
profile_revision = "$PROFILE"
worker_commit = "$WORKER_COMMIT"
image_id = "$IMAGE_ID"
config_fingerprint = "$FINGERPRINT"
TOML
```

### 1.8 Khối OCR cho `backend/.env.properties`
```bash
source <(grep '^CRED_SHA=' ~/cv-ocr-private/values.txt | sed 's/^/export /')
cat <<OUT
CV_OCR_LOCAL_PROFILE_REVISION=$PROFILE
cv.ocr.integration.workers.local_worker.credential-sha256[0]=$CRED_SHA
cv.ocr.integration.workers.local_worker.profiles[0]=$PROFILE
cv.ocr.integration.profiles.$PROFILE.result-version=cv-compass.ocr/2.1
cv.ocr.integration.profiles.$PROFILE.worker-commit=$WORKER_COMMIT
cv.ocr.integration.profiles.$PROFILE.image-id=$IMAGE_ID
cv.ocr.integration.profiles.$PROFILE.config-fingerprint=$FINGERPRINT
cv.ocr.integration.profiles.$PROFILE.engines-json=$(cat ~/cv-ocr-private/engines.json)
OUT
```
Khối này **thay toàn bộ** dòng OCR cũ trong `.env.properties` (kể cả `profiles.local-v2-…`).

---

## 2. Token llm-worker dùng chung cho pull + normalize (làm 1 lần)

```bash
mkdir -p ~/cv-llm-private && chmod 700 ~/cv-llm-private
(umask 077; python3 -c "import secrets,sys;sys.stdout.write(secrets.token_urlsafe(32))" > ~/cv-llm-private/worker.token)
chmod 600 ~/cv-llm-private/worker.token
export LLM_SHA=$(python3 -c "import hashlib;print(hashlib.sha256(open('$HOME/cv-llm-private/worker.token').read().strip().encode()).hexdigest())")
echo "LLM_SHA=$LLM_SHA" > ~/cv-llm-private/values.txt
echo "$LLM_SHA"
```
Giữ token cũ thay vì tạo mới: thay dòng `(umask 077; ...)` bằng
`read -rs T && printf '%s' "$T" > ~/cv-llm-private/worker.token && unset T` rồi tính SHA như trên.

Dán vào `backend/.env.properties` — **2 dòng cùng 1 giá trị**:
```properties
cv.mapping.remote.workers.local_llm.credential-sha256[0]=<LLM_SHA>
cv.catalog.normalization.workers.local_llm.credential-sha256[0]=<LLM_SHA>
```
Không tính SHA bằng `echo token | sha256sum` (băm cả ký tự xuống dòng → 401).

---

## 3. File `~/cv-compass/llm-worker/.env` (WSL)

Các khóa không bí mật ở trên phải đặt đúng như vậy (`CVC_LLM_DATES=v3`, `CVC_LLM_QUOTE_MATCH=tolerant`, `CVC_LLM_MAX_OUTPUT_TOKENS=6000`). Nếu chép từ `llm-worker/.env.example`, kiểm lại 3 khóa này (file mẫu có thể còn `CVC_LLM_DATES=v2`), rồi điền `OPENAI_API_KEY`.

```bash
# Provider: OpenAI GPT-6 Luna, effort low.
CVC_LLM_PROVIDER=openai
CVC_LLM_ALLOW_API=true
CVC_LLM_MODEL=gpt-6-luna
CVC_LLM_REASONING_EFFORT=low
OPENAI_API_KEY=<API key OpenAI>

# Extraction tf (engine 3.0), theo cấu hình đã bench.
CVC_LLM_EXTRACTION=tf
CVC_LLM_MODE=whole
CVC_LLM_PROMPT_RULES=v4
CVC_LLM_NAME_STYLE=clean
CVC_LLM_DATES=v3
CVC_LLM_QUOTE_MATCH=tolerant
CVC_LLM_NAME_TRIM=on
CVC_LLM_WHOLE_PERSONAL=false
CVC_LLM_MAX_OUTPUT_TOKENS=6000

# Kết nối.
CVC_LLM_BACKEND_URL=http://127.0.0.1:8080
CVC_NORM_BATCH=10
```
Không đặt `CVC_LLM_WORKER_TOKEN` trong file này (code từ chối). Nếu batch thử thấy lỗi cắt câu trả lời
(`done_reason=length`, `LLM_INVALID_JSON` tăng) → nâng `CVC_LLM_MAX_OUTPUT_TOKENS` lên 8000.

---

## 4. Khởi động lại backend (PowerShell, `E:\cv-compass`)

Sau khi `backend/.env.properties` đã có khối OCR (1.8) và 2 dòng SHA llm (mục 2):
```powershell
.\scripts\dev-down.ps1
.\scripts\dev-up.ps1 -Database Dev
```
Kiểm WSL gọi được backend: `curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8080/api/documents` → ra mã số (vd 401), không phải `000`.

---

## 5. Chạy hằng ngày

### Terminal WSL 1 — OCR worker
```bash
source <(grep -E '^(PY|BUILD|PROFILE|IMAGE_ID)=' ~/cv-ocr-private/values.txt | sed 's/^/export /')
docker image inspect "$IMAGE_ID" --format 'image OK: {{.Id}}'
ls -la ~/cv-ocr-private/spool        # có halt.json → xem mục 7
cd ~/cv-compass
export CV_COMPASS_OCR_TOKEN="$(cat ~/cv-ocr-private/worker.token)"
"$PY" worker/run_pull_worker.py --config ~/cv-ocr-private/pull.toml --once   # lần đầu: thử 1 việc
"$PY" worker/run_pull_worker.py --config ~/cv-ocr-private/pull.toml          # chạy liên tục
```

### Terminal WSL 2 — llm-worker pull (mapping)
```bash
cd ~/cv-compass/llm-worker && export PYTHONPATH=src
export CVC_LLM_WORKER_TOKEN="$(cat ~/cv-llm-private/worker.token)"
printf '%s' "$CVC_LLM_WORKER_TOKEN" | sha256sum | cut -c1-64   # phải trùng dòng dưới
grep '^LLM_SHA=' ~/cv-llm-private/values.txt
python3.14 -m cv_compass_llm check          # backend + token + key OpenAI, không gửi CV
python3.14 -m cv_compass_llm pull --once    # lần đầu: thử 1 việc
python3.14 -m cv_compass_llm pull
```

### Terminal WSL 3 — llm-worker normalize
```bash
cd ~/cv-compass/llm-worker && export PYTHONPATH=src
export CVC_LLM_WORKER_TOKEN="$(cat ~/cv-llm-private/worker.token)"
printf '%s' "$CVC_LLM_WORKER_TOKEN" | sha256sum | cut -c1-64   # phải trùng LLM_SHA và trùng terminal 2
python3.14 -m cv_compass_llm normalize --once
python3.14 -m cv_compass_llm normalize
```
Hai terminal đọc **cùng 1 file token** → cùng SHA. Lệch thì dừng, không chạy tiếp.
Không ghi token vào `~/.bashrc`; `export` chỉ sống trong terminal đó — mở terminal mới thì chạy lại khối tương ứng.

---

## 6. Chạy lại toàn bộ CV cũ (tốn phí LLM — làm theo `docs/llm/tf-runbook.md`)

1. Backend đã ở config v3 (`llm-extraction-config-v3.json`), **llm-worker tắt**.
2. Chạy SQL đếm "trước" trong runbook (chỉ in số đếm).
3. Bật OCR worker, tạo OCR lại cho **1 batch nhỏ**.
4. Bật pull (terminal 2) và normalize (terminal 3).
5. Chạy SQL "sau": mỗi CV chỉ 1 job engine 3.0 `COMPLETED`, không có CV nào >1.
6. Ổn rồi mới OCR lại các batch còn lại → rebuild search index → bench.

---

## 7. Lỗi thường gặp

| Triệu chứng | Nguyên nhân / cách xử lý |
|---|---|
| OCR `401` | Token OCR khác SHA `local_worker.credential-sha256[0]` |
| OCR `403` | Tên profile 2 bên khác nhau |
| OCR `422` / `INVALID_PROVENANCE` | image/commit/fingerprint/engines lệch backend → làm lại 1.4–1.8 |
| OCR thoát `PIPELINE_REGISTRY` | `pull.toml` lệch `pipeline.toml` → làm lại 1.5, 1.7 |
| `WORKER_HALTED ... OPERATOR_RECOVERY_REQUIRED` | Có `halt.json` trong spool → dừng worker, báo chủ dự án xử lý; **không xóa file spool** |
| llm `401` ở cả pull và normalize | SHA trong backend sai hoặc backend chưa khởi động lại |
| llm `401` chỉ 1 bên | Dòng SHA của cổng đó sai (pull = `cv.mapping.remote...`, normalize = `cv.catalog.normalization...`) |
| llm báo lỗi token trong `.env` | Xóa `CVC_LLM_WORKER_TOKEN` khỏi `llm-worker/.env` |
| `check` lỗi OpenAI | `OPENAI_API_KEY` sai/hết hạn hoặc `CVC_LLM_ALLOW_API` chưa `true` |
| Docker `Input/output error` | Quit Docker Desktop → PowerShell `wsl --shutdown` → mở lại Docker Desktop, chờ Engine running → nạp lại biến từ `values.txt` |
