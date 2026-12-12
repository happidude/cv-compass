import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, expect, it, vi } from "vitest";
import { ActionMenu } from "../src/features/candidates/action-menu";

afterEach(() => vi.restoreAllMocks());
const items = (onSelect = () => {}) => [
  { label: "Sửa mục", onSelect },
  { label: "Khóa mục", disabled: true, onSelect },
  { label: "Xóa mục", danger: true, onSelect },
];
const renderMenu = (onSelect?: () => void) =>
  render(
    <div>
      <ActionMenu label="Thao tác" items={items(onSelect)} />
      <button type="button">Ngoài</button>
    </div>,
  );

it("moves with arrow keys, Home and End and wraps around", async () => {
  renderMenu();
  const user = userEvent.setup();
  await user.click(screen.getByRole("button", { name: "Thao tác" }));
  const [edit, locked, remove] = screen.getAllByRole("menuitem");
  expect(edit).toHaveFocus();
  await user.keyboard("{ArrowDown}");
  expect(locked).toHaveFocus();
  expect(locked).toHaveAttribute("aria-disabled", "true");
  await user.keyboard("{End}");
  expect(remove).toHaveFocus();
  await user.keyboard("{ArrowDown}");
  expect(edit).toHaveFocus();
  await user.keyboard("{ArrowUp}");
  expect(remove).toHaveFocus();
  await user.keyboard("{Home}");
  expect(edit).toHaveFocus();
});

it("closes on an outside click and does not select a disabled item", async () => {
  const onSelect = vi.fn();
  renderMenu(onSelect);
  const user = userEvent.setup();
  const trigger = screen.getByRole("button", { name: "Thao tác" });
  await user.click(trigger);
  await user.click(screen.getByRole("menuitem", { name: "Khóa mục" }));
  expect(onSelect).not.toHaveBeenCalled();
  expect(screen.getByRole("menu")).toBeVisible();
  await user.click(screen.getByRole("button", { name: "Ngoài" }));
  expect(screen.queryByRole("menu")).toBeNull();
});

it("returns focus to the trigger on Tab and after a cancelled confirm", async () => {
  vi.spyOn(window, "confirm").mockReturnValue(false);
  renderMenu(() => {
    window.confirm("x");
  });
  const user = userEvent.setup();
  const trigger = screen.getByRole("button", { name: "Thao tác" });
  await user.click(trigger);
  await user.keyboard("{Tab}");
  expect(screen.queryByRole("menu")).toBeNull();
  await user.click(trigger);
  await user.click(screen.getByRole("menuitem", { name: "Xóa mục" }));
  await vi.waitFor(() => expect(trigger).toHaveFocus());
});

it("leaves Escape alone while the menu is closed", async () => {
  const outer = vi.fn();
  render(
    <div onKeyDown={outer}>
      <ActionMenu label="Thao tác" items={items()} />
    </div>,
  );
  const user = userEvent.setup();
  await user.tab();
  await user.keyboard("{Escape}");
  expect(outer).toHaveBeenCalled();
});
