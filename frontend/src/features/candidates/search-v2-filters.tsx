import { useId, useState } from "react";
import { Empty } from "../../shared/ui";
import type { SearchV2Options, SearchV2Request } from "./search-v2-schema";

export type FilterDraft = {
  provinces: string[];
  from: string;
  to: string;
  gender: "" | "MALE" | "FEMALE";
  languages: string[];
};
export const emptyFilters: FilterDraft = {
  provinces: [],
  from: "",
  to: "",
  gender: "",
  languages: [],
};
export function birthYearError(
  filters: FilterDraft,
  year = new Date().getFullYear(),
) {
  if (
    [filters.from, filters.to].some(
      (value) =>
        value !== "" &&
        (!/^\d{4}$/.test(value) ||
          Number(value) < 1900 ||
          Number(value) > year),
    )
  )
    return `Năm sinh phải là số nguyên từ 1900 đến ${year}.`;
  if (filters.from && filters.to && Number(filters.from) > Number(filters.to))
    return "Năm sinh từ phải nhỏ hơn hoặc bằng năm sinh đến.";
  return "";
}
export function requestFilters(draft: FilterDraft): SearchV2Request["filters"] {
  return {
    ...(draft.provinces.length ? { provinces: draft.provinces } : {}),
    ...(draft.from || draft.to
      ? {
          birthYear: {
            ...(draft.from ? { from: Number(draft.from) } : {}),
            ...(draft.to ? { to: Number(draft.to) } : {}),
          },
        }
      : {}),
    ...(draft.gender ? { gender: draft.gender } : {}),
    ...(draft.languages.length ? { languages: draft.languages } : {}),
  };
}
function fold(value: string) {
  return value
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[đĐ]/g, "d")
    .toLowerCase()
    .trim();
}
export function matchingProvinces(options: SearchV2Options, text: string) {
  const query = fold(text);
  return options.provinces.filter(
    (province) =>
      fold(province.name).includes(query) ||
      options.provinceAliases.some(
        (alias) =>
          alias.code === province.code && fold(alias.alias).includes(query),
      ),
  );
}
function toggle(values: string[], value: string) {
  return values.includes(value)
    ? values.filter((item) => item !== value)
    : [...values, value];
}
export function SearchV2Filters({
  options,
  value,
  onChange,
  onCommit,
}: {
  options: SearchV2Options;
  value: FilterDraft;
  onChange: (value: FilterDraft, draftingYear?: boolean) => void;
  onCommit: () => void;
}) {
  const id = useId();
  const [provinceText, setProvinceText] = useState("");
  const provinces = matchingProvinces(options, provinceText);
  const error = birthYearError(value);
  return (
    <div className="search-v2__filters">
      <fieldset>
        <legend>Tỉnh/TP</legend>
        <details className="disclosure">
          <summary>Chọn tỉnh/TP ({value.provinces.length})</summary>
          <label className="field">
            Tìm tỉnh/TP
            <input
              className="input"
              type="search"
              value={provinceText}
              onChange={(event) => setProvinceText(event.target.value)}
            />
          </label>
          <div className="search-v2__province-options">
            {provinces.map((province) => (
              <label className="checkbox" key={province.code}>
                <input
                  type="checkbox"
                  checked={value.provinces.includes(province.code)}
                  onChange={() =>
                    onChange({
                      ...value,
                      provinces: toggle(value.provinces, province.code),
                    })
                  }
                />
                {province.name}
              </label>
            ))}
            {!provinces.length && (
              <Empty inline>Không có tỉnh/TP phù hợp.</Empty>
            )}
          </div>
        </details>
        {!!value.provinces.length && (
          <p className="muted">
            Đã chọn:{" "}
            {options.provinces
              .filter((p) => value.provinces.includes(p.code))
              .map((p) => p.name)
              .join(", ")}
          </p>
        )}
      </fieldset>
      <fieldset aria-describedby={error ? `${id}-error` : undefined}>
        <legend>Năm sinh</legend>
        <div className="search-v2__years">
          {(["from", "to"] as const).map((bound) => (
            <label className="field" key={bound}>
              {bound === "from" ? "Năm sinh từ" : "Năm sinh đến"}
              <input
                className="input"
                inputMode="numeric"
                value={value[bound]}
                onBlur={onCommit}
                onKeyDown={(event) => {
                  if (event.key === "Enter") {
                    event.preventDefault();
                    onCommit();
                  }
                }}
                aria-invalid={!!error}
                aria-describedby={error ? `${id}-error` : undefined}
                onChange={(event) =>
                  onChange({ ...value, [bound]: event.target.value }, true)
                }
              />
            </label>
          ))}
        </div>
        {error && (
          <p id={`${id}-error`} role="alert" className="field-row__issue">
            {error}
          </p>
        )}
      </fieldset>
      <fieldset role="radiogroup" aria-labelledby={`${id}-gender`}>
        <legend id={`${id}-gender`}>Giới tính</legend>
        {(
          [
            ["MALE", "Nam"],
            ["FEMALE", "Nữ"],
            ["", "Không lọc"],
          ] as const
        ).map(([code, label]) => (
          <label className="checkbox" key={code}>
            <input
              type="radio"
              name={`${id}-gender`}
              checked={value.gender === code}
              onChange={() =>
                onChange({
                  ...value,
                  gender: code,
                })
              }
            />
            {label}
          </label>
        ))}
      </fieldset>
      <fieldset>
        <legend>Ngôn ngữ</legend>
        {options.languages.map((language) => (
          <label className="checkbox" key={language.code}>
            <input
              type="checkbox"
              checked={value.languages.includes(language.code)}
              disabled={
                value.languages.length >= 10 &&
                !value.languages.includes(language.code)
              }
              onChange={() =>
                onChange({
                  ...value,
                  languages: toggle(value.languages, language.code),
                })
              }
            />
            {language.label}
          </label>
        ))}
        {!options.languages.length && (
          <p className="muted">Chưa có ngôn ngữ trong danh mục.</p>
        )}
      </fieldset>
    </div>
  );
}
