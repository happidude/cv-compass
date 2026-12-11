import { test, expect, type Page } from "@playwright/test";
import { searchV2Suggestions } from "../../src/mocks/search-v2";
import { filterOptions, groupedPage } from "../fixtures/search-v2";

// Register in the existing HTTP project to reuse its authenticated profile/PDF fixture.
export function searchV2BrowserTests(setup: (page: Page) => Promise<unknown>) {
  test("Search v2 S5b: suggestion, chip, old province, groups and profile evidence without URL text", async ({
    page,
  }) => {
    await setup(page);
    const requests: Record<string, unknown>[] = [];
    await page.route("**/api/candidates/search/v2/options", (route) =>
      route.fulfill({ json: filterOptions }),
    );
    await page.route("**/api/candidates/search/v2/suggest", (route) =>
      route.fulfill({ json: searchV2Suggestions }),
    );
    await page.route("**/api/candidates/search/v2", (route) => {
      const body = route.request().postDataJSON();
      requests.push(body);
      expect(new URL(route.request().url()).search).toBe("");
      return route.fulfill({
        json: body.cursor
          ? {
              ...groupedPage,
              content: [
                {
                  ...groupedPage.content[0],
                  id: 4,
                  fullName: "Ứng viên tiếp theo",
                },
              ],
              hasNext: false,
              nextCursor: null,
            }
          : groupedPage,
      });
    });
    await page.goto("/search");
    await page
      .getByRole("combobox", { name: "Điều kiện tìm kiếm" })
      .fill("minh");
    await page
      .getByRole("option", { name: /Chức danh: Quản lý minh họa/ })
      .click();
    await expect(
      page.getByRole("list", { name: "Điều kiện đã chọn" }),
    ).toContainText("Chức danh: Quản lý minh họa");
    await page.getByText("Chọn tỉnh/TP (0)", { exact: true }).click();
    await page.getByLabel("Tìm tỉnh/TP").fill("binh duong");
    await page.getByLabel("Thành phố Hồ Chí Minh", { exact: true }).click();
    await expect(
      page.getByLabel("Thành phố Hồ Chí Minh", { exact: true }),
    ).toBeChecked();
    for (const group of ["Khớp đúng", "Tương đương", "Chưa rõ"]) {
      await expect(
        page
          .getByRole("region", { name: group, exact: true })
          .getByRole("heading"),
      ).toContainText("1 đã tải");
    }
    for (const reason of [
      "Công ty: qua tập đoàn mẹ",
      "Sản phẩm: gần đúng 0,86",
      "Chức danh: tương đương",
      "Thiếu: năm sinh, tỉnh",
      "AI đề xuất",
    ]) {
      await expect(
        page.getByText(reason, { exact: false }).first(),
      ).toBeVisible();
    }
    expect(requests.at(-1)).toMatchObject({
      position: { titles: { ids: [11] } },
      filters: { provinces: ["ho chi minh"] },
    });
    await page.getByRole("button", { name: "Xem thêm" }).click();
    await expect(
      page.getByRole("link", { name: "Ứng viên tiếp theo" }),
    ).toBeVisible();
    expect(requests.at(-1)).toMatchObject({
      cursor: "synthetic-cursor",
      filters: { provinces: ["ho chi minh"] },
    });
    await expect(page.getByRole("button", { name: "Xem thêm" })).toHaveCount(0);
    await expect(page).toHaveURL(/\/search$/);
    expect(page.url()).not.toContain("minh");
    await page.setViewportSize({ width: 768, height: 900 });
    expect(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= window.innerWidth,
      ),
    ).toBe(true);
    await page
      .getByRole("link", { name: /Xem trích đoạn/ })
      .first()
      .click();
    await expect(page).toHaveURL(/\/candidates\/1$/);
    await expect(
      page.locator("#experience-11111111-1111-4111-8111-111111111111"),
    ).toBeFocused();
    await expect(page.getByRole("blockquote")).toContainText(
      "Synthetic quote page three",
    );
    await expect(
      page.getByLabel("Tài liệu nguồn", { exact: true }),
    ).toHaveValue("2");
    await expect(
      page.getByRole("img", { name: "PDF tài liệu 2, trang 3" }),
    ).toBeVisible();
    await page.goBack();
    await expect(
      page.getByRole("list", { name: "Điều kiện đã chọn" }),
    ).toContainText("Quản lý minh họa");
    await expect(
      page.getByLabel("Thành phố Hồ Chí Minh", { exact: true }),
    ).toBeChecked();
    await expect(page).toHaveURL(/\/search$/);
  });
}
