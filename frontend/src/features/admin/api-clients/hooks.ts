import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClientLogs, getApiClients, issueApiClient, revokeApiClient } from './api';
import type { ApiClientLogsQuery, ApiClientsQuery } from './api';
import { apiClientsKeys } from './keys';

export function useApiClients(query: ApiClientsQuery = {}) {
  return useQuery({
    queryKey: apiClientsKeys.list(query),
    queryFn: () => getApiClients(query),
    placeholderData: keepPreviousData,
  });
}

export function useApiClientLogs(query: ApiClientLogsQuery = {}) {
  return useQuery({
    queryKey: apiClientsKeys.logs(query),
    queryFn: () => getApiClientLogs(query),
    placeholderData: keepPreviousData,
  });
}

/**
 * 발급 응답에만 있는 토큰 원문이 캐시에 남지 않도록 `gcTime: 0`으로 둔다(결과를 쓰는 화면이 사라지면 바로 버린다).
 * 화면은 토큰을 한 번 보여 준 뒤 `reset()`을 부르고, 상태·저장소·로그에 옮겨 담지 않는다.
 */
export function useIssueApiClient() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: issueApiClient,
    gcTime: 0,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: apiClientsKeys.all }),
  });
}

export function useRevokeApiClient() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: revokeApiClient,
    onSuccess: () => queryClient.invalidateQueries({ queryKey: apiClientsKeys.all }),
  });
}
