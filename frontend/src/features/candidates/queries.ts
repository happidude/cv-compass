import {
  keepPreviousData,
  useInfiniteQuery,
  useQuery,
  useMutation,
  useQueries,
} from "@tanstack/react-query";
import {
  candidateKeys,
  getHistory,
  getProfile,
  getProposals,
  listCandidates,
  searchCandidates,
  getSearchOptions,
  suggestCompanies,
  getSearchV2Options,
  suggestV2,
  parseV2,
  searchV2,
  personV2,
} from "./api";
import type { SearchV2Request } from "./search-v2-schema";
export const useCandidates = (before?: string) =>
  useQuery({
    queryKey: candidateKeys.list(before),
    queryFn: ({ signal }) => listCandidates(before, signal),
  });
export const useCandidateSearch = (filters: string) =>
  useInfiniteQuery({
    queryKey: candidateKeys.search(filters),
    queryFn: ({ pageParam, signal }) =>
      searchCandidates(filters, pageParam, signal),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) =>
      page.hasNext ? (page.nextCursor ?? undefined) : undefined,
    // Never ask the API for an unfiltered search over the whole corpus.
    enabled: filters !== "",
    placeholderData: keepPreviousData,
  });
export const useSearchOptions = () =>
  useQuery({
    queryKey: candidateKeys.searchOptions,
    queryFn: ({ signal }) => getSearchOptions(signal),
  });
export const useCompanySuggestions = (q: string) =>
  useQuery({
    queryKey: candidateKeys.companies(q),
    queryFn: ({ signal }) => suggestCompanies(q, signal),
    enabled: q.trim().length > 0,
  });
export const useProfile = (id: string) =>
  useQuery({
    queryKey: candidateKeys.detail(id),
    queryFn: ({ signal }) => getProfile(id, signal),
  });
export const useProposals = (id: string) =>
  useQuery({
    queryKey: candidateKeys.proposals(id),
    queryFn: ({ signal }) => getProposals(id, signal),
  });
export const useHistory = (id: string, before?: string) =>
  useQuery({
    queryKey: candidateKeys.history(id, before),
    queryFn: ({ signal }) => getHistory(id, before, signal),
  });

export const useSearchV2Options = () =>
  useQuery({
    queryKey: candidateKeys.v2Options,
    queryFn: ({ signal }) => getSearchV2Options(signal),
  });
export const useSuggestV2 = (text: string) =>
  useQuery({
    queryKey: candidateKeys.v2Suggest(text),
    queryFn: ({ signal }) => suggestV2(text, signal),
    enabled:
      Array.from(text.trim()).length >= 2 && Array.from(text).length <= 100,
    retry: false,
  });
export const useParseV2 = () => useMutation({ mutationFn: parseV2 });
export const useSearchV2Pages = (
  request: SearchV2Request | null,
  cursors: (string | null)[],
) =>
  useQueries({
    queries: cursors.map((cursor) => ({
      queryKey: candidateKeys.v2Search(request, cursor),
      queryFn: ({ signal }: { signal: AbortSignal }) =>
        searchV2({ ...request!, cursor }, signal),
      enabled: request !== null,
      retry: false,
    })),
  });
export const usePersonV2 = (text: string) =>
  useQuery({
    queryKey: candidateKeys.v2Person(text),
    queryFn: ({ signal }) => personV2(text, signal),
    enabled: text !== "",
    retry: false,
  });
