import { useCallback, useEffect, useRef, useState } from "react";
import type { KeyboardEvent, PointerEvent } from "react";

const KEY = "cvc.profile.sourcePct";
const MIN = 30;
const MAX = 65;
const clamp = (n: number) => Math.min(MAX, Math.max(MIN, Math.round(n)));
const initial = () => {
  const fallback = window.innerWidth >= 1440 ? 45 : 40;
  try {
    const stored = Number(window.localStorage.getItem(KEY));
    return Number.isFinite(stored) && stored > 0 ? clamp(stored) : fallback;
  } catch {
    // Storage can be blocked (private mode, policy); the default ratio is fine.
    return fallback;
  }
};

/** Width share (percent) of the source column, remembered across visits. */
export function useSourceRatio() {
  const [pct, setPct] = useState(initial);
  const set = useCallback((next: number) => {
    const value = clamp(next);
    setPct(value);
    try {
      window.localStorage.setItem(KEY, String(value));
    } catch {
      // Not persisting is acceptable; the ratio still applies for this visit.
    }
  }, []);
  return [pct, set] as const;
}

/** Draggable and keyboard-operable divider between profile and source column. */
export function SplitHandle({
  pct,
  onChange,
}: {
  pct: number;
  onChange: (pct: number) => void;
}) {
  const dragging = useRef(false);
  const [active, setActive] = useState(false);
  useEffect(() => {
    if (!active) return;
    const stop = () => {
      dragging.current = false;
      setActive(false);
    };
    window.addEventListener("pointerup", stop);
    return () => window.removeEventListener("pointerup", stop);
  }, [active]);
  const move = (event: PointerEvent<HTMLDivElement>) => {
    if (!dragging.current) return;
    const box = event.currentTarget.parentElement?.getBoundingClientRect();
    if (box && box.width > 0)
      onChange(((box.right - event.clientX) / box.width) * 100);
  };
  const key = (event: KeyboardEvent<HTMLDivElement>) => {
    const step = event.shiftKey ? 10 : 2;
    if (event.key === "ArrowLeft") onChange(pct + step);
    else if (event.key === "ArrowRight") onChange(pct - step);
    else return;
    event.preventDefault();
  };
  return (
    <div
      role="separator"
      aria-orientation="vertical"
      aria-label="Kéo để đổi độ rộng khung PDF"
      aria-valuemin={MIN}
      aria-valuemax={MAX}
      aria-valuenow={pct}
      tabIndex={0}
      className={"split-handle" + (active ? " split-handle--active" : "")}
      onPointerDown={(event) => {
        dragging.current = true;
        setActive(true);
        event.currentTarget.setPointerCapture?.(event.pointerId);
      }}
      onPointerMove={move}
      onKeyDown={key}
    />
  );
}
