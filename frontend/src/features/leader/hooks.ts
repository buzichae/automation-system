import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { getLeaderFeed, getLeaderHome, getLeaderTasks } from './api';
import type { LeaderFeedQuery, LeaderTasksQuery } from './api';
import { leaderKeys } from './keys';

export function useLeaderTasks(query: LeaderTasksQuery) {
  return useQuery({
    queryKey: leaderKeys.tasks(query),
    queryFn: () => getLeaderTasks(query),
    placeholderData: keepPreviousData,
  });
}

export function useLeaderHome(business?: string) {
  return useQuery({ queryKey: leaderKeys.home(business), queryFn: () => getLeaderHome(business) });
}

export function useLeaderFeed(query: LeaderFeedQuery = {}) {
  return useQuery({
    queryKey: leaderKeys.feed(query),
    queryFn: () => getLeaderFeed(query),
    placeholderData: keepPreviousData,
  });
}
