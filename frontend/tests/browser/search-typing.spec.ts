import { test, expect, type Page } from "@playwright/test";

// Telex/VNI engines send Backspace + replacement text without waiting for React.
// Each step is either literal text to type, or [deleteCount, replacement].
type Step = string | [number, string];
const words: { name: string; steps: Step[]; expected: string }[] = [
  {
    name: "tiếng",
    steps: ["tie", [1, "ê"], [1, "ế"], "ng"],
    expected: "tiếng",
  },
  {
    name: "làm ở",
    steps: ["la", [1, "à"], "m o", [1, "ở"]],
    expected: "làm ở",
  },
  { name: "nè", steps: ["ne", [1, "è"]], expected: "nè" },
];
const box = (page: Page) =>
  page.getByRole("combobox", { name: "Điều kiện tìm kiếm" });

test.beforeEach(async ({ page }) => {
  await page.goto("/search");
  await box(page).click();
});

for (const word of words) {
  test(`telex keyboard burst: ${word.name}`, async ({ page }) => {
    const input = box(page);
    // Fire every operation in one synchronous task, as a native IME does.
    await input.evaluate((el, steps) => {
      const field = el as HTMLInputElement;
      const set = Object.getOwnPropertyDescriptor(
        HTMLInputElement.prototype,
        "value",
      )!.set!;
      const write = (value: string) => {
        set.call(field, value);
        field.dispatchEvent(new Event("input", { bubbles: true }));
      };
      for (const step of steps as (string | [number, string])[]) {
        if (typeof step === "string")
          for (const ch of step) write(field.value + ch);
        else write(field.value.slice(0, -step[0]) + step[1]);
      }
    }, word.steps);
    await page.waitForTimeout(300);
    await expect(input).toHaveValue(word.expected);
  });
  test(`telex keyboard events: ${word.name}`, async ({ page }) => {
    const input = box(page);
    for (const step of word.steps) {
      if (typeof step === "string") await page.keyboard.type(step);
      else {
        for (let i = 0; i < step[0]; i++)
          await page.keyboard.press("Backspace");
        await page.keyboard.insertText(step[1]);
      }
    }
    await page.waitForTimeout(300);
    await expect(input).toHaveValue(word.expected);
  });
  test(`CDP composition: ${word.name}`, async ({ page }) => {
    const input = box(page);
    const cdp = await page.context().newCDPSession(page);
    // Compose the final word through successive IME updates, then commit.
    let typed = "";
    for (const step of word.steps) {
      typed =
        typeof step === "string"
          ? typed + step
          : typed.slice(0, -step[0]) + step[1];
      await cdp.send("Input.imeSetComposition", {
        text: typed,
        selectionStart: typed.length,
        selectionEnd: typed.length,
      });
    }
    await cdp.send("Input.insertText", { text: word.expected });
    await page.waitForTimeout(300);
    await expect(input).toHaveValue(word.expected);
  });
}
