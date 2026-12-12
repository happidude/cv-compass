import { useEffect, useRef, useState } from "react";
import type { KeyboardEvent, ReactNode } from "react";
import { MoreHorizontal } from "lucide-react";

export type ActionMenuItem = {
  label: string;
  icon?: ReactNode;
  danger?: boolean;
  disabled?: boolean;
  onSelect: () => void;
};

/** Small "⋯" menu: button + menu with Esc, outside click and arrow keys. */
export function ActionMenu({
  label,
  items,
}: {
  label: string;
  items: readonly ActionMenuItem[];
}) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!open) return;
    const outside = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener("mousedown", outside);
    root.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus();
    return () => document.removeEventListener("mousedown", outside);
  }, [open]);
  const close = (restore: boolean) => {
    setOpen(false);
    if (restore) trigger.current?.focus();
  };
  const key = (event: KeyboardEvent<HTMLDivElement>) => {
    if (!open) return;
    if (event.key === "Escape") {
      event.stopPropagation();
      close(true);
      return;
    }
    const nodes = [
      ...(root.current?.querySelectorAll<HTMLElement>('[role="menuitem"]') ??
        []),
    ];
    const at = nodes.indexOf(document.activeElement as HTMLElement);
    const target =
      event.key === "ArrowDown"
        ? nodes[(at + 1) % nodes.length]
        : event.key === "ArrowUp"
          ? nodes[(at - 1 + nodes.length) % nodes.length]
          : event.key === "Home"
            ? nodes[0]
            : event.key === "End"
              ? nodes[nodes.length - 1]
              : undefined;
    if (target) {
      event.preventDefault();
      target.focus();
    } else if (event.key === "Tab") close(true);
  };
  return (
    <div className="action-menu" ref={root} onKeyDown={key}>
      <button
        ref={trigger}
        type="button"
        className="btn btn--secondary btn--sm action-menu__trigger"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={label}
        onClick={() => setOpen(!open)}
      >
        <MoreHorizontal size={14} aria-hidden="true" />
      </button>
      {open && (
        <div role="menu" aria-label={label} className="action-menu__list">
          {items.map((item) => (
            <button
              key={item.label}
              type="button"
              role="menuitem"
              className={
                "action-menu__item" +
                (item.danger ? " action-menu__item--danger" : "")
              }
              tabIndex={-1}
              aria-disabled={item.disabled || undefined}
              onClick={() => {
                if (item.disabled) return;
                close(false);
                item.onSelect();
                // The item unmounts with the menu; if nothing took focus (for
                // example a cancelled confirm), keep keyboard users on the trigger.
                setTimeout(() => {
                  const active = window.document.activeElement;
                  if (!active || active === window.document.body)
                    trigger.current?.focus();
                }, 0);
              }}
            >
              {item.icon}
              {item.label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
