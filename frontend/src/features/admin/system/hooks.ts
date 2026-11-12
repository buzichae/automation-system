import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { importsKeys } from '@/features/admin/imports';
import { tasksKeys } from '@/features/tasks';
import { exportSettings, getAuditLogs, getSettings, previewSettingsImport, sendAlertTest, updateSettings } from './api';
import type { AuditQuery, SettingsPatch, TransferKind } from './api';
import { systemKeys } from './keys';

export function useSettings() {
  return useQuery({ queryKey: systemKeys.settings(), queryFn: getSettings });
}

/**
 * 임박 기준 영업일 수(dueSoonBusinessDays)가 바뀌면 할 일의 상태(임박)가 달라지므로
 * 설정뿐 아니라 할 일·과정·리더 홈 쿼리도 다시 불러온다.
 */
export function useUpdateSettings() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (patch: SettingsPatch) => updateSettings(patch),
    onSuccess: (settings) => {
      queryClient.setQueryData(systemKeys.settings(), settings);
      return queryClient.invalidateQueries({ queryKey: tasksKeys.all });
    },
  });
}

/** 보내기만 하고 서버 데이터는 바뀌지 않으므로 캐시를 건드리지 않는다 */
export function useSendAlertTest() {
  return useMutation({ mutationFn: sendAlertTest });
}

/** 사용자가 버튼을 눌렀을 때만 받는 파일이라 쿼리가 아니라 뮤테이션으로 둔다 */
export function useExportSettings() {
  return useMutation({ mutationFn: (kind: TransferKind) => exportSettings(kind) });
}

/** 저장은 하지 않지만 서버가 미리보기 작업을 가져오기 기록에 남기므로 기록을 다시 불러온다 */
export function usePreviewSettingsImport() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ kind, file }: { kind: TransferKind; file: File }) => previewSettingsImport(kind, file),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: importsKeys.all }),
  });
}

export function useAuditLogs(query: AuditQuery = {}) {
  return useQuery({
    queryKey: systemKeys.audit(query),
    queryFn: () => getAuditLogs(query),
    placeholderData: keepPreviousData,
  });
}
