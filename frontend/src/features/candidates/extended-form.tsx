import { useState } from "react";
import { Button } from "../../shared/ui";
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
  onSave,
  onCancel,
}: {
  title: string;
  fields: readonly Field[];
  initial?: ExtendedItem;
  fixed?: Record<string, unknown>;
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
  const set = (key: string, value: Value) => {
    setValues({ ...values, [key]: value });
    setTouched(new Set(touched).add(key));
  };
  return (
    <form
      className="form-card"
      aria-label={title}
      onSubmit={async (event) => {
        event.preventDefault();
        setBusy(true);
        try {
          // The page shows the server error; the form stays open for correction.
          await onSave(buildPayload(fields, values, touched, fixed));
        } catch {
          /* handled by the caller */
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
                min={f.type === "year" || f.type === "number" ? 0 : undefined}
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
          Phần chuẩn hóa chỉ được gửi khi bạn sửa; xóa trống một ô đã sửa là yêu
          cầu xóa giá trị đó.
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
