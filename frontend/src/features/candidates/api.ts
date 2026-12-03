import { get, post, RequestError } from "../../shared/http";
import {
  v2OptionsSchema,
  v2SuggestSchema,
  v2ParseSchema,
  v2SearchSchema,
  v2PersonSchema,
  type SearchV2Request,
} from "./search-v2-schema";
import {
  historySchema,
  pageSchema,
  profileSchema,
  proposalsSchema,
  searchPageSchema,
  searchOptionsSchema,
  companySuggestionsSchema,
} from "./schema";
export const candidateKeys = {
  list: (before?: string) => ["candidates", before] as const,
  detail: (id: string) => ["candidate", id] as const,
  proposals: (id: string) => ["proposals", id] as const,
  history: (id: string, before?: string) => ["history", id, before] as const,
  search: (filters: string) => ["candidate-search", filters] as const,
  searchOptions: ["candidate-search-options"] as const,
  companies: (q: string) => ["candidate-search-companies", q] as const,
  v2Options: ["candidate-search-v2-options"] as const,
  v2Suggest: (text: string) => ["candidate-suggest-v2", text] as const,
  v2Search: (request: SearchV2Request | null, cursor: string | null) =>
    ["candidate-search-v2", request, cursor] as const,
  v2Person: (text: string) => ["candidate-person-v2", text] as const,
};
export const listCandidates = (before?: string, signal?: AbortSignal) =>
  get(
    "/candidates" + (before ? "?beforeId=" + before : ""),
    pageSchema,
    signal,
  );
export const getProfile = (id: string, signal?: AbortSignal) =>
  get("/candidates/" + id, profileSchema, signal);
export const getProposals = (id: string, signal?: AbortSignal) =>
  get("/candidates/" + id + "/proposals", proposalsSchema, signal);
export const getHistory = (id: string, before?: string, signal?: AbortSignal) =>
  get(
    "/candidates/" + id + "/history" + (before ? "?beforeId=" + before : ""),
    historySchema,
    signal,
  );
export function searchCandidates(
  filters: string,
  cursor: string | undefined,
  signal?: AbortSignal,
) {
  const params = new URLSearchParams(filters);
  if (cursor !== undefined) params.set("cursor", cursor);
  return get("/candidates/search?" + params, searchPageSchema, signal);
}
export const getSearchOptions = (signal?: AbortSignal) =>
  get("/candidates/search/options", searchOptionsSchema, signal);
export const suggestCompanies = (q: string, signal?: AbortSignal) =>
  get(
    "/candidates/search/companies?" + new URLSearchParams({ q }),
    companySuggestionsSchema,
    signal,
  );

export async function getSearchV2Options(signal?: AbortSignal) {
  try {
    return await get("/candidates/search/v2/options", v2OptionsSchema, signal);
  } catch (error) {
    if (error instanceof RequestError && error.status === 404) return null;
    throw error;
  }
}
export const suggestV2 = (text: string, signal?: AbortSignal) =>
  post("/candidates/search/v2/suggest", { text }, v2SuggestSchema, signal);
export const parseV2 = (text: string) =>
  post("/candidates/search/v2/parse", { text }, v2ParseSchema);
export const searchV2 = (request: SearchV2Request, signal?: AbortSignal) =>
  post("/candidates/search/v2", request, v2SearchSchema, signal);
export const personV2 = (text: string, signal?: AbortSignal) =>
  post("/candidates/search/v2/person", { text }, v2PersonSchema, signal);
