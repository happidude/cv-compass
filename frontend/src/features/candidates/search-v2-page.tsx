import {
  useEffect,
  useId,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { useQueryClient } from "@tanstack/react-query";
import { Link, useLocation, useNavigate } from "react-router-dom";

import {
  Button,
  Empty,
  ErrorNotice,
  Loading,
  Notice,
  PageHeader,
  Panel,
} from "../../shared/ui";
import {
  useSearchV2Options,
  useParseV2,
  usePersonV2,
  useSearchV2Pages,
  useSuggestV2,
} from "./queries";
import type {
  SearchChip,
  SearchChoice,
  SearchV2Request,
} from "./search-v2-schema";

import {
  birthYearError,
  emptyFilters,
  requestFilters,
  SearchV2Filters,
  type FilterDraft,
} from "./search-v2-filters";
import { candidateKeys } from "./api";
import { SearchV2Results } from "./search-v2-results";
import { RequestError } from "../../shared/http";
import { cn } from "../../shared/utils";

const maxChips = 10;
function chipKey(chip: SearchChip) {
  return `${chip.type}:${"id" in chip ? chip.id : "code" in chip ? chip.code : "label" in chip ? chip.label : chip.text}`;
}
function uniqueChips(chips: SearchChip[]) {
  return chips.filter(
    (chip, index) =>
      chips.findIndex((item) => chipKey(item) === chipKey(chip)) === index,
  );
}
const labels = {
  TITLE: "Chức danh",
  COMPANY: "Công ty",
  PRODUCT: "Sản phẩm",
  DOMAIN: "Lĩnh vực",
  FREE_TEXT: "Chữ tự do",
  AMBIGUOUS: "Chọn loại",
  SUGGEST: "Gợi ý",
};
type SearchState = {
  filters: FilterDraft;
  chips: SearchChip[];
  text: string;
  person: boolean;
  personText: string;
  equivalent: boolean;
  includeGroup: boolean;
  request: SearchV2Request | null;
  cursors: (string | null)[];
};
const initial: SearchState = {
  filters: emptyFilters,
  chips: [],
  text: "",
  person: false,
  personText: "",
  equivalent: true,
  includeGroup: true,
  request: null,
  cursors: [null],
};
function requestFor(state: SearchState): SearchV2Request | null {
  const titles: number[] = [],
    companies: number[] = [],
    products: string[] = [],
    domains: string[] = [],
    freeText: string[] = [];
  for (const chip of state.chips) {
    if (chip.type === "TITLE" && chip.id) titles.push(Number(chip.id));
    if (chip.type === "COMPANY" && chip.id) companies.push(Number(chip.id));
    if (chip.type === "PRODUCT") products.push(chip.label);
    if (chip.type === "DOMAIN" && chip.code) domains.push(chip.code);
    if (chip.type === "FREE_TEXT") freeText.push(chip.text);
  }
  if (
    Object.keys(requestFilters(state.filters)).length === 0 &&
    ![titles, companies, products, domains, freeText].some(
      (items) => items.length,
    )
  )
    return null;
  return {
    position: {
      titles: { ids: titles, equivalent: state.equivalent },
      companies: { ids: companies, includeGroup: state.includeGroup },
      products: { text: products, domains },
      freeText,
    },
    filters: requestFilters(state.filters),
    cursor: null,
  };
}
function choiceChip(choice: SearchChoice): SearchChip {
  switch (choice.kind) {
    case "TITLE":
      return {
        type: "TITLE",
        kind: "TITLE",
        id: choice.id!,
        label: choice.label,
      };
    case "COMPANY":
      return {
        type: "COMPANY",
        kind: "COMPANY",
        id: choice.id!,
        label: choice.label,
      };
    case "DOMAIN":
      return {
        type: "DOMAIN",
        kind: "DOMAIN",
        code: choice.code!,
        label: choice.label,
      };
    case "PRODUCT":
      return { type: "PRODUCT", kind: "PRODUCT", label: choice.label };
  }
}

export function SearchV2Page() {
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const routed: SearchState = location.state?.searchV2 ?? initial;
  // The typed text lives here, not in router state: a router round trip per
  // keystroke hands React a stale value between keys and corrupts IME input.
  const [text, setText] = useState(routed.text);
  const syncedText = useRef(routed.text);
  const state = useMemo<SearchState>(
    () => ({ ...routed, text }),
    [routed, text],
  );
  const options = useSearchV2Options();
  const latest = useRef(state);
  useLayoutEffect(() => {
    latest.current = state;
  }, [state]);
  const [debounced, setDebounced] = useState("");
  const composing = useRef(false);
  const [active, setActive] = useState(-1);
  const [open, setOpen] = useState(false);
  const [message, setMessage] = useState("");
  const listId = useId();
  const inputId = `${listId}-input`;
  const toggleHintId = `${listId}-toggles`;
  const previousResultsId = `${listId}-previous`;
  const inputRef = useRef<HTMLInputElement>(null);
  const suggestions = useSuggestV2(state.person ? "" : debounced);
  const parser = useParseV2();
  const pages = useSearchV2Pages(
    state.person ? null : state.request,
    state.cursors,
  );
  const person = usePersonV2(state.person ? state.personText : "");
  const choices =
    debounced === text.normalize("NFC") && open ? (suggestions.data ?? []) : [];
  const expanded = choices.length > 0 && !state.person;
  const selected =
    expanded && active >= 0 && active < choices.length ? active : -1;
  const unresolved = state.chips.filter(
    (chip) => chip.type === "AMBIGUOUS" || chip.type === "SUGGEST",
  );
  const dirty =
    unresolved.length > 0 ||
    JSON.stringify(requestFor(state)) !== JSON.stringify(state.request);

  // Count of navigations this page started; Back/Forward are the other key changes.
  const ownNav = useRef(0);
  const seenKey = useRef(location.key);
  useEffect(() => {
    // History navigation restores a draft the user did not type here, even
    // when the entry's saved text equals the last synced one.
    if (seenKey.current === location.key) return;
    seenKey.current = location.key;
    if (ownNav.current > 0) {
      ownNav.current = 0; // batched renders see only the last key
      return;
    }
    syncedText.current = routed.text;
    setText(routed.text);
    setDebounced("");
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [location.key]);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(text.normalize("NFC")), 200);
    return () => clearTimeout(timer);
  }, [text]);
  useEffect(() => {
    const timer = setTimeout(() => {
      if (composing.current || syncedText.current === text) return;
      save({ ...latest.current, text }, true);
    }, 500);
    return () => clearTimeout(timer);
    // save only reads navigate; a key change cancels a pending draft save.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [text, location.key]);
  useEffect(() => {
    if (location.search) {
      ownNav.current += 1;
      navigate("/search", { replace: true, state: { searchV2: state } });
    }
  }, [location.search, navigate, state]);

  function save(next: SearchState, replace = false) {
    // A new history entry keeps the unsynced draft on the entry being left.
    ownNav.current += 1;
    if (!replace && syncedText.current !== text) {
      ownNav.current += 1;
      void navigate("/search", {
        state: { searchV2: { ...latest.current, text } },
        replace: true,
      });
    }
    syncedText.current = next.text;
    void navigate("/search", {
      state: { searchV2: { ...next, chips: uniqueChips(next.chips) } },
      replace,
    });
  }
  function apply(next: SearchState) {
    setMessage("");
    if (birthYearError(next.filters)) {
      save(next);
      return;
    }
    next = { ...next, chips: uniqueChips(next.chips) };
    const pending = next.chips.find(
      (chip) => chip.type === "AMBIGUOUS" || chip.type === "SUGGEST",
    );
    if (pending && "text" in pending) {
      setMessage(`Chọn loại cho ${pending.text}`);
      save(next);
      return;
    }
    if (
      next.chips.some(
        (chip) =>
          chip.type === "FREE_TEXT" && Array.from(chip.text).length > 100,
      )
    ) {
      setMessage(
        "Chữ tự do vượt quá 100 ký tự. Xóa chip và nhập điều kiện ngắn hơn.",
      );
      save(next);
      return;
    }
    save({ ...next, request: requestFor(next), cursors: [null] });
  }
  function add(chips: SearchChip[]) {
    const current = latest.current;
    const remaining = maxChips - current.chips.length;
    const valid = chips.filter(
      (chip) =>
        chip.type !== "FREE_TEXT" || Array.from(chip.text).length <= 100,
    );
    if (valid.length < chips.length)
      setMessage(
        "Chữ tự do vượt quá 100 ký tự nên chưa được thêm. Nhập điều kiện ngắn hơn.",
      );
    const additions = uniqueChips(valid).filter(
      (chip) => !current.chips.some((item) => chipKey(item) === chipKey(chip)),
    );
    if (additions.length > remaining)
      setMessage("Đã đạt tối đa 10 chip. Xóa chip để thêm điều kiện.");
    setText("");
    save({
      ...current,
      text: "",
      chips: [...current.chips, ...additions.slice(0, remaining)],
    });
    setOpen(false);
    setActive(-1);
    inputRef.current?.focus();
  }
  async function handleSubmit() {
    setOpen(false);
    setActive(-1);
    setMessage("");
    const query = state.text.normalize("NFC").trim();
    if (state.person) {
      if (query) save({ ...state, personText: query });
      return;
    }
    if (!query) {
      apply(state);
      return;
    }
    if (state.chips.length >= maxChips) {
      setMessage("Đã đạt tối đa 10 chip. Xóa chip để thêm điều kiện.");
      return;
    }
    const snapshot = state;
    try {
      const parsed = await parser.mutateAsync(query);
      // A late parse must never replace a newer draft or restored history entry.
      if (latest.current !== snapshot) return;
      add(parsed.chips);
      if (parsed.truncated)
        setMessage("Câu tìm đã được rút gọn ở giới hạn 10 chip.");
    } catch {
      /* ErrorNotice owns safe error text. */
    }
  }
  const results = pages
    .flatMap((page) => page.data?.content ?? [])
    .filter(
      (row, index, rows) =>
        rows.findIndex((item) => item.id === row.id) === index,
    );
  const lastPage = pages.at(-1);
  const error = pages.find((page) => page.error)?.error;
  return (
    <>
      <PageHeader
        title="Tìm kiếm & xếp hạng"
        description="Thêm chức danh, công ty, sản phẩm hoặc lĩnh vực thành điều kiện tìm kiếm."
      />
      <Panel padded>
        <form
          role="search"
          className="search-v2"
          onSubmit={(event) => {
            event.preventDefault();
            void handleSubmit();
          }}
        >
          <label className="checkbox search-v2__mode">
            <input
              type="checkbox"
              checked={state.person}
              onChange={(event) => {
                setText("");
                save({ ...state, person: event.target.checked, text: "" });
                setOpen(false);
                setActive(-1);
              }}
            />
            Tìm theo thông tin cá nhân
          </label>
          <div className="search-v2__input">
            <div className="field combobox">
              <label htmlFor={inputId}>
                {state.person ? "Tên / SĐT / email" : "Điều kiện tìm kiếm"}
              </label>
              <div className="combobox__control">
                <input
                  ref={inputRef}
                  id={inputId}
                  className="input"
                  role={state.person ? undefined : "combobox"}
                  aria-autocomplete={state.person ? undefined : "list"}
                  aria-expanded={state.person ? undefined : expanded}
                  aria-controls={state.person ? undefined : listId}
                  aria-activedescendant={
                    selected < 0 ? undefined : `${listId}-${selected}`
                  }
                  autoComplete="off"
                  maxLength={state.person ? 100 : 300}
                  value={state.text}
                  onChange={(event) => {
                    setText(event.target.value);
                    setActive(-1);
                    setOpen(true);
                  }}
                  onCompositionStart={() => {
                    composing.current = true;
                  }}
                  onCompositionEnd={() => {
                    composing.current = false;
                  }}
                  onBlur={() => {
                    setOpen(false);
                    setActive(-1);
                  }}
                  onKeyDown={(event) => {
                    // Enter/arrows during IME composition belong to the IME.
                    if (
                      event.nativeEvent.isComposing ||
                      event.keyCode === 229
                    ) {
                      if (event.key === "Enter") event.preventDefault();
                      return;
                    }
                    if (event.key === "Escape") {
                      setOpen(false);
                      setActive(-1);
                    }
                    if (
                      (event.key === "ArrowDown" || event.key === "ArrowUp") &&
                      suggestions.data?.length &&
                      debounced === text.normalize("NFC") &&
                      !state.person
                    ) {
                      event.preventDefault();
                      setOpen(true);
                      const length = suggestions.data.length;
                      setActive((index) =>
                        event.key === "ArrowDown"
                          ? (index + 1) % length
                          : index < 0
                            ? length - 1
                            : (index - 1 + length) % length,
                      );
                    }
                    if (event.key === "Enter" && selected >= 0) {
                      event.preventDefault();
                      add([choiceChip(choices[selected])]);
                    }
                  }}
                />
                <ul
                  id={listId}
                  role="listbox"
                  aria-label="Gợi ý điều kiện"
                  className="combobox__list"
                  hidden={!expanded}
                >
                  {choices.map((choice, index) => (
                    <li
                      id={`${listId}-${index}`}
                      role="option"
                      aria-selected={selected === index}
                      key={`${choice.kind}-${choice.id ?? choice.code ?? choice.label}`}
                      className="combobox__option"
                      onMouseDown={(event) => event.preventDefault()}
                      onClick={() => add([choiceChip(choice)])}
                    >
                      {labels[choice.kind]}: {choice.label} ·{" "}
                      {choice.candidateCount} ứng viên
                      {choice.parentName
                        ? ` · Tập đoàn mẹ: ${choice.parentName}`
                        : ""}
                    </li>
                  ))}
                </ul>
              </div>
            </div>
            <Button type="submit" disabled={parser.isPending}>
              Tìm kiếm
            </Button>
          </div>
          {!state.person && (
            <>
              <p className="muted">
                Chọn gợi ý hoặc nhấn Enter để thêm chip, rồi bấm Tìm kiếm. Thay
                đổi chip đang có sẽ tìm ngay.
              </p>
              {dirty && (
                <Notice>Điều kiện thay đổi — bấm Tìm để áp dụng</Notice>
              )}
              {state.chips.some(
                (chip) => chip.type === "TITLE" || chip.type === "COMPANY",
              ) && (
                <p id={toggleHintId} className="muted">
                  Tương đương áp dụng cho mọi chip chức danh; gồm công ty con áp
                  dụng cho mọi chip công ty.
                </p>
              )}
              <ul className="filter-chips" aria-label="Điều kiện đã chọn">
                {state.chips.map((chip, index) => (
                  <li
                    className={cn(
                      "filter-chip",
                      (chip.type === "AMBIGUOUS" || chip.type === "SUGGEST") &&
                        "filter-chip--pending",
                    )}
                    key={chipKey(chip)}
                  >
                    <span>
                      {labels[chip.type]}:{" "}
                      {"label" in chip ? chip.label : chip.text}
                    </span>
                    {(chip.type === "AMBIGUOUS" || chip.type === "SUGGEST") && (
                      <span
                        className="filter-chip__actions"
                        role="group"
                        aria-label={`Chọn loại cho ${chip.text}`}
                      >
                        {chip.type === "SUGGEST" && <span>Có phải …?</span>}
                        {(chip.type === "AMBIGUOUS"
                          ? chip.options
                          : chip.candidates
                        ).map((choice, option) => (
                          <Button
                            size="sm"
                            variant="secondary"
                            key={option}
                            onClick={() =>
                              apply({
                                ...state,
                                chips: state.chips.map((item, i) =>
                                  i === index ? choiceChip(choice) : item,
                                ),
                              })
                            }
                          >
                            {chip.type === "SUGGEST"
                              ? `Có phải ${choice.label}?`
                              : `${labels[choice.kind]}: ${choice.label}`}
                          </Button>
                        ))}
                        <Button
                          size="sm"
                          variant="ghost"
                          onClick={() =>
                            apply({
                              ...state,
                              chips: state.chips.map((item, i) =>
                                i === index
                                  ? { type: "FREE_TEXT", text: chip.text }
                                  : item,
                              ),
                            })
                          }
                        >
                          Dùng chữ tự do
                        </Button>
                      </span>
                    )}
                    {chip.type === "TITLE" && (
                      <Button
                        size="sm"
                        variant="ghost"
                        aria-pressed={state.equivalent}
                        aria-describedby={toggleHintId}
                        onClick={() =>
                          apply({ ...state, equivalent: !state.equivalent })
                        }
                      >
                        Tương đương
                      </Button>
                    )}
                    {chip.type === "COMPANY" && (
                      <Button
                        size="sm"
                        variant="ghost"
                        aria-pressed={state.includeGroup}
                        aria-describedby={toggleHintId}
                        onClick={() =>
                          apply({ ...state, includeGroup: !state.includeGroup })
                        }
                      >
                        Gồm công ty con
                      </Button>
                    )}
                    <Button
                      size="sm"
                      variant="ghost"
                      aria-label={`Xóa ${"label" in chip ? chip.label : chip.text}`}
                      onClick={() => {
                        setMessage("");
                        apply({
                          ...state,
                          chips: state.chips.filter((_, i) => i !== index),
                        });
                      }}
                    >
                      ×
                    </Button>
                  </li>
                ))}
              </ul>
            </>
          )}
          {!state.person && options.error && (
            <ErrorNotice
              error={options.error}
              retry={() => void options.refetch()}
            />
          )}
          {message && <Notice role="status">{message}</Notice>}
          {parser.error && !state.person && (
            <ErrorNotice error={parser.error} />
          )}
          {suggestions.error && open && !state.person && (
            <ErrorNotice error={suggestions.error} />
          )}
        </form>
      </Panel>
      <div className="search-v2__layout">
        <div className="search-v2__aside">
          {!state.person && options.data && (
            <Panel title="Bộ lọc" padded>
              <SearchV2Filters
                options={options.data}
                value={state.filters}
                onChange={(filters, draftingYear) => {
                  const next = { ...state, filters };
                  const changedYear =
                    filters.from === state.filters.from
                      ? filters.to
                      : filters.from;
                  if (
                    draftingYear &&
                    (birthYearError(filters) || changedYear === "")
                  )
                    save(next, true);
                  else apply(next);
                }}
                onCommit={() => {
                  if (dirty) apply(state);
                }}
              />
            </Panel>
          )}
        </div>
        <div aria-live="polite" aria-atomic="false">
          <Panel title="Kết quả" padded>
            {!state.person && state.request && dirty && (
              <Notice>
                <span id={previousResultsId}>
                  Kết quả của điều kiện trước. Bấm Tìm để áp dụng điều kiện hiện
                  tại.
                </span>
              </Notice>
            )}
            {state.person ? (
              <>
                {!state.personText ? (
                  <Empty>Nhập tên, SĐT hoặc email rồi bấm Tìm kiếm.</Empty>
                ) : person.isPending ? (
                  <Loading />
                ) : person.error ? (
                  <ErrorNotice error={person.error} />
                ) : (
                  <>
                    <ul className="search-v2__results">
                      {person.data?.content.map((row) => (
                        <li key={row.id}>
                          <Link to={`/candidates/${row.id}`}>
                            {row.fullName ?? `Ứng viên #${row.id}`}
                          </Link>
                          <p>
                            {row.bestTitle ?? "Chưa rõ chức danh"} ·{" "}
                            {row.bestCompany ?? "Chưa rõ công ty"}
                          </p>
                        </li>
                      ))}
                    </ul>
                    {person.data?.content.length === 0 && (
                      <Empty>Không tìm thấy ứng viên phù hợp.</Empty>
                    )}
                  </>
                )}
              </>
            ) : !state.request ? (
              <Empty>Nhập từ khóa hoặc chọn bộ lọc để tìm ứng viên</Empty>
            ) : (
              <>
                {pages.some((page) => page.isPending) && <Loading />}
                {error && (
                  <ErrorNotice
                    error={error}
                    retry={() => {
                      void pages.forEach((page) => page.refetch());
                    }}
                  />
                )}
                {error instanceof RequestError &&
                  error.status === 400 &&
                  error.fields.includes("cursor") && (
                    <Button
                      variant="secondary"
                      onClick={() => {
                        queryClient.removeQueries({
                          queryKey: candidateKeys
                            .v2Search(state.request, null)
                            .slice(0, 2),
                        });
                        save({ ...state, cursors: [null] });
                      }}
                    >
                      Tải lại từ đầu
                    </Button>
                  )}
                {error instanceof RequestError &&
                  error.status === 400 &&
                  error.fields.map((field) => (
                    <p key={field} className="field-row__issue">
                      {searchFieldError(field)}
                    </p>
                  ))}
                <SearchV2Results
                  rows={results}
                  keywords={[
                    ...(state.request?.position.freeText ?? []),
                    ...(state.request?.position.products.text ?? []),
                  ]}
                  describedBy={dirty ? previousResultsId : undefined}
                />
                {!error &&
                  pages.every((page) => !page.isPending) &&
                  results.length === 0 && (
                    <Empty>Không tìm thấy ứng viên phù hợp.</Empty>
                  )}
                {lastPage?.data?.hasNext && lastPage.data.nextCursor && (
                  <Button
                    variant="secondary"
                    disabled={lastPage.isFetching}
                    onClick={() =>
                      save({
                        ...state,
                        cursors: [...state.cursors, lastPage.data!.nextCursor],
                      })
                    }
                  >
                    Xem thêm
                  </Button>
                )}
              </>
            )}
          </Panel>
        </div>
      </div>
    </>
  );
}

function searchFieldError(field: string) {
  const label = field.startsWith("filters.provinces")
    ? "Tỉnh/TP"
    : field.startsWith("filters.birthYear")
      ? "Năm sinh"
      : field.startsWith("filters.gender")
        ? "Giới tính"
        : field.startsWith("filters.languages")
          ? "Ngôn ngữ"
          : field.startsWith("position.titles")
            ? "Chức danh"
            : field.startsWith("position.companies")
              ? "Công ty"
              : field.startsWith("position.products")
                ? "Sản phẩm / lĩnh vực"
                : field === "cursor"
                  ? "Trang kết quả"
                  : "Điều kiện tìm kiếm";
  return label + ": giá trị chưa hợp lệ. Vui lòng kiểm tra và tìm lại.";
}
