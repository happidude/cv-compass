import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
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
  ["CURRENT", "Tỉnh/thành hiện hành"],
  ["FORMER", "Tỉnh cũ trước sáp nhập"],
] as const;

export function ProvinceSelect({
  options,
  value,
  onToggle,
  onClear,
}: {
  options: SearchV2Options;
  value: string[];
  onToggle: (code: string) => void;
  onClear?: () => void;
}) {
  const id = useId();
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const rootRef = useRef<HTMLFieldSetElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  const searchRef = useRef<HTMLInputElement>(null);
  const toggleRef = useRef<HTMLButtonElement>(null);
  const labelId = `${id}-label`;
  const close = () => {
    setOpen(false);
    toggleRef.current?.focus();
  };
  useEffect(() => {
    if (!open) return;
    searchRef.current?.focus();
    // Click outside closes without stealing focus from the clicked control.
    const onDown = (event: MouseEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", onDown);
    return () => document.removeEventListener("mousedown", onDown);
  }, [open]);
  const found = matchingProvinces(options, text);
  const selected = options.provinces.filter((p) => value.includes(p.code));
  function moveFocus(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key === "Escape") {
      event.stopPropagation();
      close();
      return;
    }
    if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
    const stops = Array.from(
      panelRef.current?.querySelectorAll<HTMLElement>(
        "input[type=search], input[type=checkbox]",
      ) ?? [],
    );
    const at = stops.indexOf(event.target as HTMLElement);
    if (at < 0) return;
    event.preventDefault();
    const next = event.key === "ArrowDown" ? at + 1 : at - 1;
    stops[Math.max(0, Math.min(stops.length - 1, next))]?.focus();
  }
  return (
    <fieldset
      className="search-v2__provinces"
      ref={rootRef}
      onBlur={(event) => {
        // Focus left the whole control (keyboard or programmatic): close.
        const next = event.relatedTarget as Node | null;
        if (open && next && !rootRef.current?.contains(next)) setOpen(false);
      }}
    >
      <legend id={labelId}>Tỉnh/TP</legend>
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
      <div
        id={`${id}-panel`}
        ref={panelRef}
        role="dialog"
        aria-labelledby={labelId}
        className="province-popover"
        hidden={!open}
        onKeyDown={moveFocus}
      >
        <label className="field">
          Tìm tỉnh/TP
          <input
            ref={searchRef}
            className="input"
            type="search"
            value={text}
            placeholder="Tên hoặc tên viết tắt, không cần dấu"
            onChange={(event) => setText(event.target.value)}
          />
        </label>
        <div className="province-popover__bar">
          <span className="muted nums">Đã chọn {value.length}</span>
          <Button
            type="button"
            size="sm"
            variant="ghost"
            disabled={!value.length}
            onClick={() => onClear?.()}
          >
            Bỏ chọn
          </Button>
        </div>
        <div className="search-v2__province-options">
          {groups.map(([status, title]) => {
            const items = found.filter((p: Province) => p.status === status);
            const label = `${title} (${items.length})`;
            return (
              items.length > 0 && (
                <div
                  role="group"
                  aria-label={label}
                  key={status}
                  className="search-v2__province-group"
                >
                  <h4>{label}</h4>
                  {items.map((province) => (
                    <label className="province-option" key={province.code}>
                      <input
                        type="checkbox"
                        checked={value.includes(province.code)}
                        onChange={() => onToggle(province.code)}
                      />
                      <span>
                        {province.name}
                        {province.currentName && (
                          <small className="muted">
                            nay thuộc {province.currentName}
                          </small>
                        )}
                      </span>
                    </label>
                  ))}
                </div>
              )
            );
          })}
          {!found.length && <Empty inline>Không có tỉnh/TP phù hợp.</Empty>}
        </div>
      </div>
      {!!selected.length && (
        <ul className="filter-chips" aria-label="Tỉnh/TP đã chọn">
          {selected.map((province) => (
            <li className="filter-chip" key={province.code}>
              <span>{province.name}</span>
              <Button
                type="button"
                size="sm"
                variant="ghost"
                aria-label={`Bỏ chọn ${province.name}`}
                onClick={() => onToggle(province.code)}
              >
                ×
              </Button>
            </li>
          ))}
        </ul>
      )}
    </fieldset>
  );
}
