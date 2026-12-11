import { setupWorker } from "msw/browser";
import { handlers } from "./handlers";
import { searchV2Handlers } from "./search-v2";
// Browser tests of the legacy search page set this flag (via addInitScript);
// page.route cannot intercept requests that the mock service worker answers.
export const legacySearchFlag = "cv-compass.mock.legacy-search";
// v2 handlers go first so the v2 options endpoint wins over the legacy 404
// stub; the csrf stub (first entry) stays with the shared handlers.
const v2 = localStorage.getItem(legacySearchFlag)
  ? []
  : searchV2Handlers.slice(1);
export const worker = setupWorker(...v2, ...handlers);
