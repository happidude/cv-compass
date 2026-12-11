import { useState } from "react";
import { Button } from "../../shared/ui";
import { editErrorMessage } from "./edit-error";
import type { Field } from "./extended-specs";
import type { ExtendedItem } from "./schema";

type Value = string | boolean;

/** Builds the SAVE body: text fields trim to null when empty, salary normalization only when touched. */
export function buildPayload(
  fields: readonly Field[],
  values: Record<string, Value>,
  touched: ReadonlySet<string>,
  fixed: Record<string, unknown>,
) {
  const data: Record<string, unknown> = { ...fixed };
  for (const field of fields) {
    if (field.normalized && !touched.has(field.key)) continue;
    const value = values[field.key];
    if (field.type === "bool") data[field.key] = value === true;
    else {
      const text = String(value).trim();
      data[field.key] =
        text === ""
          ? null
          : field.type === "year" || field.type === "number"
            ? Number(text)
            : text;
    }
  }
  return data;
}

export function ExtendedForm({
  title,
  fields,
  initial,
  fixed = {},
  allNormalized = false,
  validate,
  onSave,
  onCancel,
}: {
  title: string;
  fields: readonly Field[];
  initial?: ExtendedItem;
  fixed?: Record<string, unknown>;
  /** Send every normalized key (rows HR already edited keep no parser result to fall back on). */
  allNormalized?: boolean;
  validate?: (data: Record<string, unknown>) => string | undefined;
  onSave: (data: Record<string, unknown>) => Promise<void>;
  onCancel: () => void;
}) {
  const [values, setValues] = useState<Record<string, Value>>(() =>
    Object.fromEntries(
      fields.map((f) => [
        f.key,
        initial ? f.read(initial) : f.type === "bool" ? false : "",
      ]),
    ),
  );
  const [touched, setTouched] = useState<ReadonlySet<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  // A changed "Nguyên văn" makes the backend re-parse, so old normalized values must not be pinned.
  const rawChanged =
    !!initial &&
    fields.some((f) => f.key === "raw" && values.raw !== f.read(initial));
  const sendAll = allNormalized && !rawChanged;
  const set = (key: string, value: Value) => {
    const field = fields.find((f) => f.key === key);
    if (field?.upper && typeof value === "string") value = value.toUpperCase();
    setValues({ ...values, [key]: value });
    setTouched(new Set(touched).add(key));
  };
  return (
    <form
      className="form-card"
      aria-label={title}
      onSubmit={async (event) => {
        event.preventDefault();
        setError(undefined);
        const data = buildPayload(
          fields,
          values,
          sendAll
            ? new Set(fields.filter((f) => f.normalized).map((f) => f.key))
            : touched,
          fixed,
        );
        const invalid = validate?.(data);
        if (invalid) return setError(invalid);
        setBusy(true);
        try {
          // The form stays open for correction; the page alert shows the same message.
          await onSave(data);
        } catch (failure) {
          setError(editErrorMessage(failure));
        } finally {
          setBusy(false);
        }
      }}
    >
      <h3>{title}</h3>
      <div className="form-grid">
        {fields.map((f) => (
          <label key={f.key} className="field">
            {f.label}
            {f.type === "select" ? (
              <select
                className="select"
                required={f.required}
                value={String(values[f.key])}
                onChange={(e) => set(f.key, e.target.value)}
              >
                <option value="">{f.required ? "Chọn" : "Không đặt"}</option>
                {f.options?.map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </select>
            ) : f.type === "bool" ? (
              <input
                type="checkbox"
                checked={values[f.key] === true}
                onChange={(e) => set(f.key, e.target.checked)}
              />
            ) : (
              <input
                className="input"
                type={
                  f.type === "year" || f.type === "number" ? "number" : "text"
                }
                step={f.type === "number" ? "any" : undefined}
                min={
                  f.type === "year" ? 1950 : f.type === "number" ? 0 : undefined
                }
                max={f.type === "year" ? 2100 : undefined}
                required={f.required}
                maxLength={f.maxLength}
                placeholder={f.hint}
                value={String(values[f.key])}
                onChange={(e) => set(f.key, e.target.value)}
              />
            )}
          </label>
        ))}
      </div>
      {fields.some((f) => f.normalized) && (
        <p className="form-note">
          {sendAll
            ? 'Dòng đã chỉnh tay: mọi ô chuẩn hóa được giữ như hiện tại, trừ ô bạn sửa. Nếu bạn đổi "Nguyên văn", các ô chuẩn hóa bạn không sửa sẽ được tính lại.'
            : 'Ô chuẩn hóa bạn không sửa sẽ được tính lại từ "Nguyên văn"; xóa trống một ô đã sửa là yêu cầu xóa giá trị đó.'}
        </p>
      )}
      {error && (
        <p role="alert" className="form-error">
          {error}
        </p>
      )}
      <div className="btn-row">
        <Button type="submit" disabled={busy}>
          Lưu
        </Button>
        <Button variant="secondary" disabled={busy} onClick={onCancel}>
          Hủy
        </Button>
      </div>
    </form>
  );
}
