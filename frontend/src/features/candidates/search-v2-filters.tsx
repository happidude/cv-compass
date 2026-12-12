import { useId } from "react";
import { ProvinceSelect } from "./search-v2-province-select";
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
export { matchingProvinces } from "./search-v2-province-select";
const languageNames: Record<string, string> = {
  en: "Tiếng Anh",
  vi: "Tiếng Việt",
  fr: "Tiếng Pháp",
  de: "Tiếng Đức",
  ja: "Tiếng Nhật",
  ko: "Tiếng Hàn",
  zh: "Tiếng Trung",
  es: "Tiếng Tây Ban Nha",
  ru: "Tiếng Nga",
  it: "Tiếng Ý",
  th: "Tiếng Thái",
};
/** Backend label wins; the map only names codes the backend left bare. */
export function languageName(code: string, label = "") {
  const text = label.trim();
  if (text && text.toLowerCase() !== code.trim().toLowerCase()) return text;
  return languageNames[code.trim().toLowerCase()] ?? (text || code);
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
  const error = birthYearError(value);
  return (
    <div className="search-v2__filters">
      <ProvinceSelect
        options={options}
        value={value.provinces}
        onToggle={(code) =>
          onChange({ ...value, provinces: toggle(value.provinces, code) })
        }
        onClear={() => onChange({ ...value, provinces: [] })}
      />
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
        <div className="search-v2__choices search-v2__choices--inline">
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
        </div>
      </fieldset>
      <fieldset>
        <legend>Ngôn ngữ</legend>
        <div className="search-v2__choices">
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
              {languageName(language.code, language.label)}
            </label>
          ))}
        </div>
        {!options.languages.length && (
          <p className="muted">Chưa có ngôn ngữ trong danh mục.</p>
        )}
      </fieldset>
    </div>
  );
}
