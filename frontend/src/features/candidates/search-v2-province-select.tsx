import { useId, useRef, useState } from "react";
import { Button, Empty } from "../../shared/ui";
import type { SearchV2Options } from "./search-v2-schema";

type Province = SearchV2Options["provinces"][number];

function fold(value: string) {
  return value
    .normalize("NFD")
    .replace(/[̀-ͯ]/g, "")
    .replace(/[đĐ]/g, "d")
    .toLowerCase()
    .trim();
}
export function matchingProvinces(options: SearchV2Options, text: string) {
  const query = fold(text);
  return options.provinces.filter(
    (province) =>
      fold(province.name).includes(query) ||
      fold(province.code).includes(query) ||
      options.provinceAliases.some(
        (alias) =>
          alias.code === province.code && fold(alias.alias).includes(query),
      ),
  );
}
const groups = [
  ["CURRENT", "Tỉnh hiện hành"],
  ["FORMER", "Tỉnh cũ (trước sáp nhập)"],
] as const;

export function ProvinceSelect({
  options,
  value,
  onToggle,
}: {
  options: SearchV2Options;
  value: string[];
  onToggle: (code: string) => void;
}) {
  const id = useId();
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const toggleRef = useRef<HTMLButtonElement>(null);
  const close = () => {
    setOpen(false);
    toggleRef.current?.focus();
  };
  const found = matchingProvinces(options, text);
  const selected = options.provinces.filter((p) => value.includes(p.code));
  return (
    <fieldset className="search-v2__provinces">
      <legend>Tỉnh/TP</legend>
      <Button
        type="button"
        variant="secondary"
        size="sm"
        ref={toggleRef}
        aria-expanded={open}
        aria-controls={`${id}-panel`}
        onClick={() => setOpen(!open)}
        onKeyDown={(event) => {
          if (event.key === "Escape") close();
        }}
      >
        Chọn tỉnh/TP ({value.length})
      </Button>
      {
        <div
          id={`${id}-panel`}
          hidden={!open}
          onKeyDown={(event) => {
            if (event.key === "Escape") close();
          }}
        >
          <label className="field">
            Tìm tỉnh/TP
            <input
              className="input"
              type="search"
              value={text}
              placeholder="Tên hoặc tên viết tắt, không cần dấu"
              onChange={(event) => setText(event.target.value)}
            />
          </label>
          <div className="search-v2__province-options">
            {groups.map(([status, title]) => {
              const items = found.filter((p: Province) => p.status === status);
              return (
                items.length > 0 && (
                  <div
                    role="group"
                    aria-label={title}
                    key={status}
                    className="search-v2__province-group"
                  >
                    <h4>{title}</h4>
                    {items.map((province) => (
                      <label className="checkbox" key={province.code}>
                        <input
                          type="checkbox"
                          checked={value.includes(province.code)}
                          onChange={() => onToggle(province.code)}
                        />
                        {province.name}
                      </label>
                    ))}
                  </div>
                )
              );
            })}
            {!found.length && <Empty inline>Không có tỉnh/TP phù hợp.</Empty>}
          </div>
        </div>
      }
      {!!selected.length && (
        <p className="muted">
          Đã chọn: {selected.map((p) => p.name).join(", ")}
        </p>
      )}
    </fieldset>
  );
}
